"""Centralized configuration for EfficientNetB0 satellite intensity training."""

from __future__ import annotations

import json
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any

VALID_OPTIMIZERS = frozenset({"adamw", "adam", "sgd"})
VALID_SCHEDULERS = frozenset({"cosine", "plateau", "none"})
VALID_IMBALANCE_STRATEGIES = frozenset({"none", "weighted_loss", "weighted_sampler"})


@dataclass
class EfficientNetTrainingConfig:
    manifest_path: str = "ml/datasets/processed/satellite/satellite_manifest.csv"
    input_size: int = 224
    batch_size: int = 16
    num_epochs: int = 25
    learning_rate: float = 3e-4
    weight_decay: float = 1e-4
    optimizer: str = "adamw"
    scheduler: str = "cosine"
    early_stopping_patience: int = 6
    random_seed: int = 42
    use_pretrained: bool = True
    allow_weight_download: bool = False
    pretrained_weights_path: str | None = None
    freeze_backbone: bool = True
    imbalance_strategy: str = "weighted_loss"
    # Share of each label given to the neighbouring classes, because T-numbers are ordered.
    neighbor_label_share: float = 0.0
    enable_horizontal_flip: bool = False
    enable_vertical_flip: bool = False
    rotation_degrees: float = 10.0
    color_jitter: float = 0.1
    num_workers: int = 2
    checkpoint_dir: str = "ml/saved_models/efficientnet_b0"
    evaluation_output_dir: str = "ml/evaluation_reports/efficientnet_b0"

    def validate(self) -> None:
        if self.input_size <= 0:
            raise ValueError("input_size must be positive.")
        if self.batch_size <= 0:
            raise ValueError("batch_size must be positive.")
        if self.num_epochs <= 0:
            raise ValueError("num_epochs must be positive.")
        if self.learning_rate <= 0:
            raise ValueError("learning_rate must be positive.")
        if self.weight_decay < 0:
            raise ValueError("weight_decay must be non-negative.")
        if self.early_stopping_patience <= 0:
            raise ValueError("early_stopping_patience must be positive.")
        if not 0 <= self.neighbor_label_share < 1:
            raise ValueError("neighbor_label_share must be at least 0 and below 1.")
        if self.num_workers < 0:
            raise ValueError("num_workers must be non-negative.")
        if self.optimizer.lower() not in VALID_OPTIMIZERS:
            raise ValueError(f"Unsupported optimizer '{self.optimizer}'. Valid: {sorted(VALID_OPTIMIZERS)}")
        if self.scheduler.lower() not in VALID_SCHEDULERS:
            raise ValueError(f"Unsupported scheduler '{self.scheduler}'. Valid: {sorted(VALID_SCHEDULERS)}")
        if self.imbalance_strategy.lower() not in VALID_IMBALANCE_STRATEGIES:
            raise ValueError(
                f"Unsupported imbalance_strategy '{self.imbalance_strategy}'. "
                f"Valid: {sorted(VALID_IMBALANCE_STRATEGIES)}"
            )

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)

    @classmethod
    def from_json(cls, path: str | Path) -> "EfficientNetTrainingConfig":
        data = json.loads(Path(path).read_text(encoding="utf-8"))
        cfg = cls(**data)
        cfg.validate()
        return cfg
