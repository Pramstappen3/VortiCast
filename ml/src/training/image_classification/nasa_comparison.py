#!/usr/bin/env python3
"""Train with the NASA colour images added, then compare with the served ensemble.

The rules are in ml/evaluation_reports/efficientnet_b0_nasa/pass_mark.md.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any

import numpy as np

from src.training.image_classification.config import EfficientNetTrainingConfig
from src.training.image_classification.tcir_comparison import compare, predict, score
from src.training.image_classification.trainer import run_training

SEEDS = (42, 43, 44)
SERVED = [Path(f"ml/saved_models/efficientnet_b0_ensemble/seed_{seed}.pt") for seed in SEEDS]
RUNS = Path("ml/saved_models/efficientnet_b0_nasa/runs")
REPORTS = Path("ml/evaluation_reports/efficientnet_b0_nasa")


def recipe(seed: int) -> EfficientNetTrainingConfig:
    return EfficientNetTrainingConfig(
        manifest_path="ml/datasets/processed/gibs/manifest.csv", batch_size=32, num_epochs=15, learning_rate=2e-4,
        early_stopping_patience=4, random_seed=seed, freeze_backbone=False, allow_weight_download=True,
        neighbor_label_share=0.2, enable_horizontal_flip=True, enable_vertical_flip=True, rotation_degrees=30.0,
        num_workers=6, checkpoint_dir=str(RUNS / f"seed_{seed}"), evaluation_output_dir=str(REPORTS),
    )


def checkpoint(seed: int) -> Path:
    return RUNS / f"seed_{seed}" / "efficientnet_b0_best.pt"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("stage", choices=["train", "validate", "test"])
    parser.add_argument("--seeds", type=int, nargs="+", default=list(SEEDS))
    args = parser.parse_args()
    if args.stage == "train":
        for seed in args.seeds:
            for epoch in run_training(recipe(seed))["history"]:
                print(seed, epoch, flush=True)
        return
    if args.stage == "validate":
        report: dict[str, Any] = {}
        for name, paths in {"new": [checkpoint(s) for s in SEEDS], "served": SERVED}.items():
            runs = [score(*predict(path, "validation")) for path in paths]
            report[name] = {"runs": runs, "mean": {k: float(np.mean([r[k] for r in runs])) for k in runs[0]},
                            "averaged_models": score(*predict(paths, "validation"))}
        new, old = report["new"]["mean"], report["served"]["mean"]
        report["passed"] = new["macro_f1"] > old["macro_f1"] and new["mean_class_distance"] < old["mean_class_distance"]
    else:
        if not json.loads((REPORTS / "validate.json").read_text())["passed"]:
            raise SystemExit("Validation checks failed, so the test images stay unused.")
        truth, new_classes = predict([checkpoint(s) for s in SEEDS], "test")
        report = {"images": len(truth), **compare(truth, new_classes, predict(SERVED, "test")[1])}
    (REPORTS / f"{args.stage}.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
