"""EfficientNetB0 satellite cyclone intensity classifier for ml-service."""

from __future__ import annotations

import io
import logging
import os
import threading
from pathlib import Path
from typing import Tuple

import torch
import torch.nn as nn
from PIL import Image, ImageOps
from torchvision import models, transforms

logger = logging.getLogger(__name__)

T_NUMBER_CLASSES = ("T1.5", "T2", "T3", "T4", "T5", "T6", "T7", "T8")
DEFAULT_CHECKPOINT_PATH = "/app/saved_models/efficientnet_b0_best.pt"
MODEL_NAME = "efficientnet_b0"
SINGLE_MODEL_VERSION = "1.0.0-finetuned"
ENSEMBLE_MODEL_VERSION = "1.1.0-ensemble"


def pad_to_square(image: Image.Image) -> Image.Image:
    """Same step as in ml/src/preprocessing/satellite_preprocessor.py, so uploads look like the training images."""
    return ImageOps.pad(image.convert("RGB"), (224, 224), method=Image.Resampling.LANCZOS, color=(0, 0, 0))


_EVAL_TRANSFORM = transforms.Compose([
    transforms.Lambda(pad_to_square),
    transforms.ToTensor(),
    transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
])


class SatelliteModelUnavailableError(RuntimeError):
    """Raised when the EfficientNetB0 checkpoint cannot be loaded."""


class SatelliteClassifier:
    """Thread-safe lazy/startup loader and predictor for EfficientNetB0.

    SATELLITE_MODEL_PATH holds one checkpoint, or several separated by commas. Several
    checkpoints form an ensemble: their class probabilities are averaged with equal weight.
    """

    def __init__(self, checkpoint_path: str | None = None) -> None:
        configured = checkpoint_path or os.getenv("SATELLITE_MODEL_PATH") or DEFAULT_CHECKPOINT_PATH
        self.checkpoint_paths = [Path(p.strip()) for p in configured.split(",") if p.strip()]
        self.model_version = ENSEMBLE_MODEL_VERSION if len(self.checkpoint_paths) > 1 else SINGLE_MODEL_VERSION
        self._lock = threading.Lock()
        self._models: list[nn.Module] | None = None
        self._device: torch.device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
        self._classes: Tuple[str, ...] = T_NUMBER_CLASSES

    def _load_unlocked(self) -> list[nn.Module]:
        if self._models is None:
            # Assigned only once every checkpoint has loaded, so a partial ensemble never serves.
            self._models = [self._load_checkpoint(path) for path in self.checkpoint_paths]
        return self._models

    def _load_checkpoint(self, path: Path) -> nn.Module:
        if not path.exists():
            raise SatelliteModelUnavailableError(
                "EfficientNetB0 satellite classification checkpoint is not available."
            )
        try:
            ckpt = torch.load(path, map_location=self._device, weights_only=False)
            state_dict = ckpt.get("model_state_dict") if isinstance(ckpt, dict) else None
            if not isinstance(state_dict, dict):
                raise SatelliteModelUnavailableError("Invalid satellite checkpoint structure.")

            class_mapping = ckpt.get("class_mapping")
            if isinstance(class_mapping, dict) and len(class_mapping) == len(T_NUMBER_CLASSES):
                ordered = tuple(k for k, _ in sorted(class_mapping.items(), key=lambda kv: kv[1]))
                if ordered != T_NUMBER_CLASSES:
                    raise SatelliteModelUnavailableError("Unexpected satellite class mapping.")

            model = models.efficientnet_b0(weights=None)
            in_features = model.classifier[1].in_features
            model.classifier[1] = nn.Linear(in_features, len(T_NUMBER_CLASSES))
            model.load_state_dict(state_dict)
            model.to(self._device)
            model.eval()
            logger.info("Loaded EfficientNetB0 satellite checkpoint %s on %s", path, self._device)
            return model
        except SatelliteModelUnavailableError:
            raise
        except Exception as exc:
            logger.exception("Failed to load EfficientNetB0 satellite checkpoint")
            raise SatelliteModelUnavailableError("Failed to initialize satellite classifier.") from exc

    def predict(self, image_bytes: bytes) -> Tuple[str, float, str, str]:
        with self._lock:
            models_ = self._load_unlocked()

        try:
            with Image.open(io.BytesIO(image_bytes)) as img:
                tensor = _EVAL_TRANSFORM(img).unsqueeze(0).to(self._device)
        except Exception as exc:
            raise ValueError("Invalid or corrupted image data.") from exc

        with torch.inference_mode():
            probs = torch.stack([torch.softmax(model(tensor), dim=1)[0] for model in models_]).mean(dim=0)
            conf, idx = torch.max(probs, dim=0)

        return self._classes[int(idx.item())], float(conf.item()), MODEL_NAME, self.model_version


_default_classifier: SatelliteClassifier | None = None


def get_satellite_classifier() -> SatelliteClassifier:
    global _default_classifier
    if _default_classifier is None:
        _default_classifier = SatelliteClassifier()
    return _default_classifier
