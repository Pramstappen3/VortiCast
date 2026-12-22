#!/usr/bin/env python3
"""Explicit CLI entry point for EfficientNetB0 satellite cyclone intensity training."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from src.training.image_classification.config import EfficientNetTrainingConfig  # noqa: E402
from src.training.image_classification.trainer import run_training  # noqa: E402


def main() -> None:
    parser = argparse.ArgumentParser(description="Train EfficientNetB0 on preprocessed satellite imagery.")
    parser.add_argument(
        "--config",
        type=str,
        default="ml/configs/efficientnet_b0.json",
        help="Path to EfficientNetB0 JSON configuration file.",
    )
    args = parser.parse_args()
    config = EfficientNetTrainingConfig.from_json(args.config)
    result = run_training(config)
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
