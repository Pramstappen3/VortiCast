#!/usr/bin/env python3
"""Fine-tune with and without TCIR pretraining, then test the best candidate against the served model.

The rules are in ml/evaluation_reports/efficientnet_b0_tcir/pass_mark.md.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any

import numpy as np
import torch
from sklearn.metrics import f1_score

from src.models.efficientnet_b0 import build_efficientnet_b0
from src.training.image_classification.config import EfficientNetTrainingConfig
from src.training.image_classification.dataset import create_dataloaders, load_and_validate_manifest
from src.training.image_classification.trainer import load_checkpoint, run_training, select_device

SERVED = Path("ml/saved_models/efficientnet_b0_finetuned/efficientnet_b0_best.pt")
BACKBONE = Path("ml/saved_models/efficientnet_b0_tcir/backbone.pt")
RUNS = Path("ml/saved_models/efficientnet_b0_tcir/runs")
REPORTS = Path("ml/evaluation_reports/efficientnet_b0_tcir")


def recipe(arm: str, seed: int) -> EfficientNetTrainingConfig:
    """The served model's settings; only the starting weights differ between arms."""
    tcir = arm == "tcir"
    return EfficientNetTrainingConfig(
        num_epochs=35, learning_rate=1e-4, early_stopping_patience=8, random_seed=seed, freeze_backbone=False,
        allow_weight_download=not tcir, pretrained_weights_path=str(BACKBONE) if tcir else None,
        num_workers=4, checkpoint_dir=str(RUNS / f"{arm}_{seed}"), evaluation_output_dir=str(REPORTS),
    )


@torch.no_grad()
def predict(checkpoints: Path | list[Path], split: str) -> tuple[np.ndarray, np.ndarray]:
    """Labels and predicted classes; several checkpoints vote by averaging their probabilities."""
    config = EfficientNetTrainingConfig()
    loader = create_dataloaders(load_and_validate_manifest(config.manifest_path), config, include_test=split == "test")[split]
    device = select_device()
    models = []
    for checkpoint in [checkpoints] if isinstance(checkpoints, Path) else checkpoints:
        model, _ = build_efficientnet_b0(freeze_backbone=False)
        load_checkpoint(checkpoint, model)
        models.append(model.to(device).eval())
    truth, pred = [], []
    for x, y in loader:
        x = x.to(device)
        probabilities = torch.stack([model(x).softmax(1) for model in models]).mean(0)
        pred.append(probabilities.argmax(1).cpu().numpy())
        truth.append(y.numpy())
    return np.concatenate(truth), np.concatenate(pred)


def score(truth: np.ndarray, pred: np.ndarray) -> dict[str, float]:
    distance = np.abs(truth - pred)
    return {
        "accuracy": float((distance == 0).mean()),
        "within_one_class": float((distance <= 1).mean()),
        "mean_class_distance": float(distance.mean()),
        "macro_f1": float(f1_score(truth, pred, average="macro", labels=range(8), zero_division=0)),
    }


def compare(truth: np.ndarray, new: np.ndarray, old: np.ndarray) -> dict[str, Any]:
    """Apply the test-set checks of the pass mark."""
    gain = np.abs(truth - new) - np.abs(truth - old)
    picks = np.random.default_rng(0).integers(0, len(gain), (10000, len(gain)))
    low, high = np.percentile(gain[picks].mean(1), [2.5, 97.5])
    a, b = score(truth, new), score(truth, old)
    checks = {
        "accuracy_up_5_points": a["accuracy"] - b["accuracy"] >= 0.05,
        "macro_f1_higher": a["macro_f1"] > b["macro_f1"],
        "distance_lower_and_clear": bool(gain.mean() < 0 and high < 0),
    }
    return {"candidate": a, "served": b, "distance_change": float(gain.mean()),
            "distance_change_95": [float(low), float(high)], "checks": checks, "passed": all(checks.values())}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("stage", choices=["train", "validate", "test", "ensemble"])
    parser.add_argument("--arm", choices=["imagenet", "tcir"])
    parser.add_argument("--seeds", type=int, nargs="+", default=[42, 43, 44])
    args = parser.parse_args()
    if args.stage == "train":
        for seed in args.seeds:
            result = run_training(recipe(args.arm, seed))
            print(args.arm, seed, "epochs", len(result["history"]), "best val loss", result["best_val_loss"], flush=True)
        return
    if args.stage == "validate":
        report: dict[str, Any] = {"served": score(*predict(SERVED, "validation"))}
        for arm in ("imagenet", "tcir"):
            for seed in args.seeds:
                path = RUNS / f"{arm}_{seed}" / "efficientnet_b0_best.pt"
                loss = torch.load(path, map_location="cpu", weights_only=False)["val_metrics"]["loss"]
                report[f"{arm}_{seed}"] = {"loss": loss, **score(*predict(path, "validation"))}
            runs = [report[f"{arm}_{seed}"] for seed in args.seeds]
            report[f"{arm}_mean"] = {k: float(np.mean([r[k] for r in runs])) for k in runs[0]}
        new, old = report["tcir_mean"], report["imagenet_mean"]
        report["passed"] = new["macro_f1"] > old["macro_f1"] and new["mean_class_distance"] < old["mean_class_distance"]
        report["candidate_seed"] = min(args.seeds, key=lambda s: report[f"tcir_{s}"]["loss"])
    elif args.stage == "ensemble":
        paths = [RUNS / f"imagenet_{seed}" / "efficientnet_b0_best.pt" for seed in args.seeds]
        report = {"seeds": args.seeds, "validation": score(*predict(paths, "validation"))}
        truth, new = predict(paths, "test")
        report |= {"images": len(truth), **compare(truth, new, predict(SERVED, "test")[1])}
    else:
        validation = json.loads((REPORTS / "validate.json").read_text())
        if not validation["passed"]:
            raise SystemExit("Validation checks failed, so the test images stay unused.")
        truth, new = predict(RUNS / f"tcir_{validation['candidate_seed']}" / "efficientnet_b0_best.pt", "test")
        report = {"images": len(truth), **compare(truth, new, predict(SERVED, "test")[1])}
    (REPORTS / f"{args.stage}.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
