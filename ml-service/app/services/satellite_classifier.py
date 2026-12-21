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
from PIL import Image
from torchvision import models, transforms

logger = logging.getLogger(__name__)

T_NUMBER_CLASSES = ("T1.5", "T2", "T3", "T4", "T5", "T6", "T7", "T8")
DEFAULT_CHECKPOINT_PATH = "/app/saved_models/efficientnet_b0_best.pt"
MODEL_NAME = "efficientnet_b0"
MODEL_VERSION = "1.0.0-finetuned"

_EVAL_TRANSFORM = transforms.Compose([
    transforms.Resize((224, 224), interpolation=transforms.InterpolationMode.BILINEAR),
    transforms.ToTensor(),
    transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
])


class SatelliteModelUnavailableError(RuntimeError):
    """Raised when the EfficientNetB0 checkpoint cannot be loaded."""


class SatelliteClassifier:
    """Thread-safe lazy/startup loader and predictor for EfficientNetB0."""

    def __init__(self, checkpoint_path: str | None = None) -> None:
        self.checkpoint_path = Path(
            checkpoint_path or os.getenv("SATELLITE_MODEL_PATH", DEFAULT_CHECKPOINT_PATH)
        )
        self._lock = threading.Lock()
        self._model: nn.Module | None = None
        self._device: torch.device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
        self._classes: Tuple[str, ...] = T_NUMBER_CLASSES

    def _load_unlocked(self) -> nn.Module:
        if self._model is not None:
            return self._model
        if not self.checkpoint_path.exists():
            raise SatelliteModelUnavailableError(
                "EfficientNetB0 satellite classification checkpoint is not available."
            )
        try:
            ckpt = torch.load(self.checkpoint_path, map_location=self._device, weights_only=False)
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
            self._model = model
            logger.info("Loaded EfficientNetB0 satellite checkpoint on %s", self._device)
            return model
        except SatelliteModelUnavailableError:
            raise
        except Exception as exc:
            logger.exception("Failed to load EfficientNetB0 satellite checkpoint")
            raise SatelliteModelUnavailableError("Failed to initialize satellite classifier.") from exc

    def predict(self, image_bytes: bytes) -> Tuple[str, float, str, str]:
        with self._lock:
            model = self._load_unlocked()

        try:
            with Image.open(io.BytesIO(image_bytes)) as img:
                rgb = img.convert("RGB")
                tensor = _EVAL_TRANSFORM(rgb).unsqueeze(0).to(self._device)
        except Exception as exc:
            raise ValueError("Invalid or corrupted image data.") from exc

        with torch.inference_mode():
            logits = model(tensor)
            probs = torch.softmax(logits, dim=1)[0]
            conf, idx = torch.max(probs, dim=0)

        return self._classes[int(idx.item())], float(conf.item()), MODEL_NAME, MODEL_VERSION


_default_classifier: SatelliteClassifier | None = None


def get_satellite_classifier() -> SatelliteClassifier:
    global _default_classifier
    if _default_classifier is None:
        _default_classifier = SatelliteClassifier()
    return _default_classifier
