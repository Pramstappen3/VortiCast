"""EfficientNetB0 model definition for 8-class satellite cyclone intensity classification."""

from __future__ import annotations

from pathlib import Path
from typing import Any

import torch
import torch.nn as nn
from torchvision.models import EfficientNet_B0_Weights, efficientnet_b0

SATELLITE_CLASSES: tuple[str, ...] = ("T1.5", "T2", "T3", "T4", "T5", "T6", "T7", "T8")
CLASS_TO_IDX: dict[str, int] = {cls: idx for idx, cls in enumerate(SATELLITE_CLASSES)}
IDX_TO_CLASS: dict[int, str] = {idx: cls for idx, cls in enumerate(SATELLITE_CLASSES)}


def set_backbone_frozen(model: nn.Module, frozen: bool) -> None:
    """Freeze or unfreeze EfficientNetB0 feature extractor parameters while keeping classifier trainable."""
    for name, param in model.named_parameters():
        if name.startswith("classifier."):
            param.requires_grad = True
        else:
            param.requires_grad = not frozen


def build_efficientnet_b0(
    num_classes: int = len(SATELLITE_CLASSES),
    use_pretrained: bool = False,
    allow_weight_download: bool = False,
    pretrained_weights_path: str | Path | None = None,
    freeze_backbone: bool = True,
) -> tuple[nn.Module, str]:
    """Build EfficientNetB0 with an 8-class linear head returning raw logits.

    Never silently downloads weights: requires either a local `pretrained_weights_path`
    or `allow_weight_download=True` when `use_pretrained=True`.
    """
    if num_classes != len(SATELLITE_CLASSES):
        raise ValueError(f"Expected {len(SATELLITE_CLASSES)} classes, got {num_classes}.")

    weight_source = "random_init"
    if use_pretrained:
        if pretrained_weights_path is not None:
            wpath = Path(pretrained_weights_path)
            if not wpath.is_file():
                raise FileNotFoundError(f"Pretrained weights file not found: {wpath}")
            model = efficientnet_b0(weights=None)
            state = torch.load(wpath, map_location="cpu", weights_only=True)
            model.load_state_dict(state, strict=False)
            weight_source = f"local:{wpath}"
        elif allow_weight_download:
            model = efficientnet_b0(weights=EfficientNet_B0_Weights.IMAGENET1K_V1)
            weight_source = "torchvision:IMAGENET1K_V1"
        else:
            raise RuntimeError(
                "Pretrained weights requested but offline mode is active "
                "(allow_weight_download=False and pretrained_weights_path=None)."
            )
    else:
        model = efficientnet_b0(weights=None)

    in_features = model.classifier[1].in_features
    model.classifier[1] = nn.Linear(in_features, num_classes)
    set_backbone_frozen(model, frozen=freeze_backbone)
    return model, weight_source


def get_model_summary(model: nn.Module, weight_source: str) -> dict[str, Any]:
    """Return architecture metadata and parameter counts."""
    total_params = sum(p.numel() for p in model.parameters())
    trainable_params = sum(p.numel() for p in model.parameters() if p.requires_grad)
    return {
        "architecture": "efficientnet_b0",
        "total_parameters": total_params,
        "trainable_parameters": trainable_params,
        "pretrained_weight_source": weight_source,
        "class_mapping": CLASS_TO_IDX,
    }
