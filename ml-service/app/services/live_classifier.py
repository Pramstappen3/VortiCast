"""T-number model for the live feed's NASA images: 11 degrees wide, centred on the storm, in colour.

It is trained only on such images, so uploaded photos keep going to the other model.
"""

import io
import logging
import math
import os
import threading
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path

import numpy as np
import torch
from PIL import Image, ImageOps
from torch import nn
from torch.nn import functional
from torchvision import models, transforms

from app.ml import storm_series
from app.services.satellite_classifier import T_NUMBER_CLASSES, SatelliteModelUnavailableError

logger = logging.getLogger("vorticast.ml.live_classifier")

MODEL_NAME = "live_nasa_convnext_tiny"
MODEL_VERSION = "2.0.0"
TRAINED_PIXELS, INPUT_PIXELS = 206, 224  # training images were stored at 206 pixels per 11 degrees
_TO_INPUT = transforms.Compose([
    transforms.ToTensor(),
    transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
])


class LiveClassifier:
    """Averages the class probabilities of one or more checkpoints over four quarter turns."""

    def __init__(self, paths: str | None = None) -> None:
        configured = paths if paths is not None else os.getenv("SATELLITE_LIVE_MODEL_PATH", "")
        self.paths = [Path(p.strip()) for p in configured.split(",") if p.strip()]
        self._lock = threading.Lock()
        self._models: list[nn.Module] | None = None

    @property
    def available(self) -> bool:
        return bool(self.paths) and all(p.is_file() for p in self.paths)

    def _build(self) -> nn.Module:
        net = models.convnext_tiny(weights=None)
        net.classifier[-1] = nn.Linear(net.classifier[-1].in_features, len(T_NUMBER_CLASSES) + 1)  # and the wind
        return net

    def _ready(self) -> list[nn.Module]:
        try:
            return self._load()
        except Exception as exc:
            logger.exception("Failed to load the live satellite model")
            raise SatelliteModelUnavailableError("Failed to initialize the live satellite model.") from exc

    def _load(self) -> list[nn.Module]:
        with self._lock:
            if self._models is None:
                loaded = []
                for path in self.paths:
                    saved = torch.load(path, map_location="cpu", weights_only=True)
                    net = self._build()
                    net.load_state_dict({k: v.float() if v.is_floating_point() else v for k, v in saved["state"].items()})
                    loaded.append(net.eval())
                self._models = loaded
            return self._models

    def predict(self, image_bytes: bytes, latitude: float) -> tuple[str, float, str, str]:
        try:
            with Image.open(io.BytesIO(image_bytes)) as opened:
                image = opened.convert("RGB").resize((TRAINED_PIXELS, TRAINED_PIXELS), Image.Resampling.BOX)
        except Exception as exc:
            raise ValueError("Invalid or corrupted image data.") from exc
        if latitude < 0:  # southern storms turn the other way, so they are mirrored as in training
            image = ImageOps.flip(image)
        x = _TO_INPUT(image.resize((INPUT_PIXELS, INPUT_PIXELS), Image.Resampling.BILINEAR))
        nets = self._ready()
        with torch.inference_mode():
            batch = torch.stack([torch.rot90(x, k, (1, 2)) for k in range(4)])
            probs = torch.stack([net(batch)[:, : len(T_NUMBER_CLASSES)].softmax(1).mean(0) for net in nets]).mean(0)
        confidence, index = probs.max(0)
        return T_NUMBER_CLASSES[int(index)], float(confidence), MODEL_NAME, MODEL_VERSION


INFRARED_NAME = "live_nasa_infrared_convnext"
INFRARED_VERSION = "3.1.0"
# Where each class after the first starts, in knots of estimated wind, and the class limits of the recorded wind.
# From ml/evaluation_reports/satellite_live/pass_mark_infrared.md. With the most likely class, T2 was never chosen.
STARTS = (22.0, 26.0, 42.0, 62.0, 93.0, 115.0, 140.4)
LIMITS = (24.3, 29.7, 44.8, 64.8, 90.2, 115.0, 140.4)
SPREAD = (6.9, 0.032)  # typical error of the estimated wind: a + b * wind
HISTORY_HOURS, HISTORY_DECAY = 36.0, 10.0
SERIES_NAME, SERIES_VERSION = "live_nasa_adt_series", "4.0.0"
SERIES_SPREAD = (5.05, 0.039)  # measured on storms that the model had not seen
GROUPS = ("Below storm strength", "Storm", "Hurricane", "Major hurricane")
GROUP_LIMITS = (34.0, 64.0, 96.0)
WIND_MEAN, WIND_STD = 55.0, 30.0
_MEAN = torch.tensor([0.485, 0.456, 0.406, 0.55, 0.42, 0.52])[:, None, None]
_STD = torch.tensor([0.229, 0.224, 0.225, 0.28, 0.24, 0.14])[:, None, None]


def chance_between(wind: float, limits: tuple[float, ...], index: int, error: tuple[float, float]) -> float:
    """Chance that the recorded wind lies between two neighbouring limits, given the estimate."""
    spread = error[0] + error[1] * max(wind, 0.0)

    def below(limit: float) -> float:
        return 0.5 * (1 + math.erf((limit - wind) / spread / math.sqrt(2)))

    return (below(limits[index]) if index < len(limits) else 1.0) - (below(limits[index - 1]) if index else 0.0)


def class_of_wind(wind: float, error: tuple[float, float] = SPREAD) -> tuple[str, float]:
    """The class and the chance that the recorded wind lies in it."""
    index = sum(wind >= start for start in STARTS)
    return T_NUMBER_CLASSES[index], chance_between(wind, LIMITS, index, error)


def group_of_wind(wind: float, error: tuple[float, float] = SPREAD) -> tuple[str, float]:
    """The strength group and the chance that the recorded wind lies in it."""
    index = sum(wind >= limit for limit in GROUP_LIMITS)
    return GROUPS[index], chance_between(wind, GROUP_LIMITS, index, error)


@dataclass(frozen=True)
class Reading:
    model_name: str
    model_version: str
    t_number: str
    confidence: float
    image_wind: float  # from this image alone
    storm_wind: float  # averaged with the storm's earlier passes
    group: str
    group_confidence: float


@dataclass(frozen=True)
class Storm:
    """Where and when the image was taken, and what else is known about the storm at that moment."""

    latitude: float
    longitude: float | None = None
    time: datetime | None = None
    earlier: list[tuple[float, float]] = field(default_factory=list)  # hours ago and wind of earlier images
    adt: np.ndarray | None = None


class SeriesModel:
    """Gradient-boosted trees that correct the averaged wind with the storm's earlier passes and CIMSS's ADT estimates."""

    def __init__(self, path: str | None = None) -> None:
        configured = path if path is not None else os.getenv("SATELLITE_SERIES_MODEL_PATH", "")
        self.path = Path(configured) if configured else None
        self._lock = threading.Lock()
        self._boosters: list | None = None

    @property
    def available(self) -> bool:
        return self.path is not None and self.path.is_file()

    def wind(self, alone: float, storm: Storm) -> float:
        import joblib
        import xgboost as xgb

        with self._lock:
            if self._boosters is None:
                saved = joblib.load(self.path)
                if tuple(saved["inputs"]) != storm_series.INPUTS:
                    raise SatelliteModelUnavailableError("The storm series model does not fit this version of the app.")
                self._boosters = saved["models"]
        row = storm_series.features([(0.0, alone), *storm.earlier], storm.adt, storm.latitude, storm.longitude, storm.time)
        matrix = xgb.DMatrix(np.array([row], np.float32))
        return row[storm_series.INPUTS.index("day_10")] + float(np.mean([b.predict(matrix)[0] for b in self._boosters]))


def with_history(wind: float, earlier: list[tuple[float, float]]) -> float:
    """Mean of the storm's estimates of the last 36 hours. Newer images count more."""
    seen = [(0.0, wind), *((h, w) for h, w in earlier if 0 <= h <= HISTORY_HOURS)]
    share = [math.exp(-h / HISTORY_DECAY) for h, _ in seen]
    return sum(s * w for s, (_, w) in zip(share, seen, strict=True)) / sum(share)


class InfraredClassifier(LiveClassifier):
    """Estimates the wind from the colour and the infrared image of one pass. The class follows from the wind."""

    def __init__(self, paths: str | None = None, series: str | None = None) -> None:
        super().__init__(paths if paths is not None else os.getenv("SATELLITE_INFRARED_MODEL_PATH", ""))
        self.series = SeriesModel(series if series is not None or paths is None else "")

    def _build(self) -> nn.Module:
        net = super()._build()
        net.features[0][0] = nn.Conv2d(6, 96, 4, 4)
        return net

    def predict(self, image_bytes: bytes, infrared_bytes: bytes, storm: Storm) -> Reading:
        try:
            with Image.open(io.BytesIO(image_bytes)) as opened:
                colour = opened.convert("RGB").resize((TRAINED_PIXELS, TRAINED_PIXELS), Image.Resampling.BOX)
            with Image.open(io.BytesIO(infrared_bytes)) as opened:
                heat = opened.convert("RGBA").resize((TRAINED_PIXELS, TRAINED_PIXELS), Image.Resampling.NEAREST)
        except Exception as exc:
            raise ValueError("Invalid or corrupted image data.") from exc
        pixels = np.asarray(heat)
        pair = np.concatenate([np.asarray(colour), pixels[..., :3] * (pixels[..., 3:] > 127)], axis=2)
        if storm.latitude < 0:
            pair = pair[::-1]
        x = torch.from_numpy(np.ascontiguousarray(pair)).permute(2, 0, 1).float()[None] / 255
        x = functional.interpolate(x, (INPUT_PIXELS, INPUT_PIXELS), mode="bilinear", align_corners=False)
        x = (x[0] - _MEAN) / _STD
        nets = self._ready()
        with torch.inference_mode():
            batch = torch.stack([torch.rot90(x, k, (1, 2)) for k in range(4)])
            wind = torch.stack([net(batch)[:, len(T_NUMBER_CLASSES)].mean() for net in nets]).mean()
        estimate = float(wind) * WIND_STD + WIND_MEAN
        if self.series.available and storm.longitude is not None and storm.time is not None:
            wind, error, model = self.series.wind(estimate, storm), SERIES_SPREAD, (SERIES_NAME, SERIES_VERSION)
        else:
            wind, error, model = with_history(estimate, storm.earlier), SPREAD, (INFRARED_NAME, INFRARED_VERSION)
        return Reading(*model, *class_of_wind(wind, error), estimate, wind, *group_of_wind(wind, error))


_live: LiveClassifier | None = None
_infrared: InfraredClassifier | None = None


def get_live_classifier() -> LiveClassifier:
    global _live
    if _live is None:
        _live = LiveClassifier()
    return _live


def get_infrared_classifier() -> InfraredClassifier:
    global _infrared
    if _infrared is None:
        _infrared = InfraredClassifier()
    return _infrared
