"""T-number model for the live feed's NASA images: 11 degrees wide, centred on the storm, in colour.

It is trained only on such images, so uploaded photos keep going to the other model.
"""

import io
import logging
import os
import threading
from pathlib import Path

import torch
from PIL import Image, ImageOps
from torch import nn
from torchvision import models, transforms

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

    def _load(self) -> list[nn.Module]:
        with self._lock:
            if self._models is None:
                loaded = []
                for path in self.paths:
                    saved = torch.load(path, map_location="cpu", weights_only=True)
                    net = models.convnext_tiny(weights=None)
                    net.classifier[-1] = nn.Linear(net.classifier[-1].in_features, len(T_NUMBER_CLASSES) + 1)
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
        try:
            nets = self._load()
        except Exception as exc:
            logger.exception("Failed to load the live satellite model")
            raise SatelliteModelUnavailableError("Failed to initialize the live satellite model.") from exc
        with torch.inference_mode():
            batch = torch.stack([torch.rot90(x, k, (1, 2)) for k in range(4)])
            probs = torch.stack([net(batch)[:, : len(T_NUMBER_CLASSES)].softmax(1).mean(0) for net in nets]).mean(0)
        confidence, index = probs.max(0)
        return T_NUMBER_CLASSES[int(index)], float(confidence), MODEL_NAME, MODEL_VERSION


_live: LiveClassifier | None = None


def get_live_classifier() -> LiveClassifier:
    global _live
    if _live is None:
        _live = LiveClassifier()
    return _live
