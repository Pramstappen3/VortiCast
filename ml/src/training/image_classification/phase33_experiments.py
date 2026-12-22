"""Phase 3.3 controlled EfficientNetB0 improvement experiments.

Preserves existing baseline and production checkpoints untouched.
Evaluates candidates strictly on validation data; evaluates only the selected
candidate once on the untouched test set after validation-only selection.
"""

from __future__ import annotations

import json
import time
from collections import Counter
from pathlib import Path

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F
from scipy.optimize import minimize_scalar
from sklearn.metrics import accuracy_score, confusion_matrix, f1_score, precision_score, recall_score
from torch.utils.data import DataLoader

from src.models.efficientnet_b0 import build_efficientnet_b0
from src.preprocessing.satellite_preprocessor import compute_class_weights
from src.training.image_classification.config import EfficientNetTrainingConfig
from src.training.image_classification.dataset import (
    SatelliteIntensityDataset,
    build_transforms,
    load_and_validate_manifest,
)
from src.training.image_classification.trainer import seed_everything

CLASSES = ("T1.5", "T2", "T3", "T4", "T5", "T6", "T7", "T8")
NUM_CLASSES = len(CLASSES)


def make_ordinal_soft_targets(targets: torch.Tensor, sigma: float = 0.75) -> torch.Tensor:
    idx = torch.arange(NUM_CLASSES, device=targets.device, dtype=torch.float32).unsqueeze(0)
    dist2 = (idx - targets.float().unsqueeze(1)) ** 2
    probs = torch.exp(-dist2 / (2.0 * sigma * sigma))
    return probs / probs.sum(dim=1, keepdim=True)


def ordinal_soft_ce_loss(
    logits: torch.Tensor,
    targets: torch.Tensor,
    class_weights: torch.Tensor,
    sigma: float = 0.75,
) -> torch.Tensor:
    soft_targets = make_ordinal_soft_targets(targets, sigma=sigma)
    log_probs = F.log_softmax(logits, dim=1)
    per_sample = -(soft_targets * log_probs).sum(dim=1)
    weights = class_weights[targets]
    return (per_sample * weights).mean()


def compute_metrics(y_true: np.ndarray, y_pred: np.ndarray, probs: np.ndarray) -> dict:
    correct = y_true == y_pred
    confs = np.max(probs, axis=1)
    ece = 0.0
    bins = np.linspace(0.0, 1.0, 11)
    for lo, hi in zip(bins[:-1], bins[1:]):
        mask = (confs > lo) & (confs <= hi) if lo > 0 else (confs >= lo) & (confs <= hi)
        if mask.any():
            ece += float((mask.sum() / len(confs)) * abs(correct[mask].mean() - confs[mask].mean()))
    y_oh = np.eye(NUM_CLASSES)[y_true]
    brier = float(np.mean(np.sum((probs - y_oh) ** 2, axis=1)))
    return {
        "accuracy": round(float(accuracy_score(y_true, y_pred)), 4),
        "adj_acc_pm1": round(float(np.mean(np.abs(y_true - y_pred) <= 1)), 4),
        "macro_p": round(float(precision_score(y_true, y_pred, average="macro", zero_division=0)), 4),
        "macro_r": round(float(recall_score(y_true, y_pred, average="macro", zero_division=0)), 4),
        "macro_f1": round(float(f1_score(y_true, y_pred, average="macro", zero_division=0)), 4),
        "weighted_p": round(float(precision_score(y_true, y_pred, average="weighted", zero_division=0)), 4),
        "weighted_r": round(float(recall_score(y_true, y_pred, average="weighted", zero_division=0)), 4),
        "weighted_f1": round(float(f1_score(y_true, y_pred, average="weighted", zero_division=0)), 4),
        "ece": round(ece, 4),
        "brier": round(brier, 4),
        "confusion_matrix": confusion_matrix(y_true, y_pred, labels=list(range(NUM_CLASSES))).tolist(),
    }


def predict_logits(model: nn.Module, loader: DataLoader, device: torch.device) -> tuple[np.ndarray, np.ndarray]:
    model.eval()
    all_logits, all_y = [], []
    with torch.inference_mode():
        for x, y in loader:
            all_logits.append(model(x.to(device)).cpu().numpy())
            all_y.append(y.numpy())
    return np.concatenate(all_y, axis=0), np.concatenate(all_logits, axis=0)


def fit_temperature(val_logits: np.ndarray, val_y: np.ndarray) -> float:
    logits_t = torch.tensor(val_logits, dtype=torch.float32)
    y_t = torch.tensor(val_y, dtype=torch.long)

    def nll(temp: float) -> float:
        return float(F.cross_entropy(logits_t / temp, y_t).item())

    res = minimize_scalar(nll, bounds=(0.25, 5.0), method="bounded")
    return float(res.x)


def run_experiment(
    name: str,
    use_ordinal: bool,
    diff_lr: bool,
    dropout_p: float,
    weight_decay: float,
    out_dir: str,
    num_epochs: int = 25,
    patience: int = 7,
    seed: int = 42,
) -> dict:
    seed_everything(seed)
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    cfg = EfficientNetTrainingConfig()
    splits = load_and_validate_manifest(cfg.manifest_path, verify_files_exist=True)

    train_ds = SatelliteIntensityDataset(
        splits["train"], transform=build_transforms(224, is_train=True, rotation_degrees=10.0, color_jitter=0.1)
    )
    val_ds = SatelliteIntensityDataset(splits["validation"], transform=build_transforms(224))
    train_loader = DataLoader(train_ds, batch_size=16, shuffle=True, num_workers=2)
    val_loader = DataLoader(val_ds, batch_size=16, shuffle=False, num_workers=2)

    train_labels = [CLASSES[s.label_idx] for s in splits["train"]]
    cw_dict = compute_class_weights(dict(Counter(train_labels)), list(CLASSES))
    class_weights = torch.tensor([cw_dict[c] for c in CLASSES], dtype=torch.float32, device=device)

    model, _ = build_efficientnet_b0(
        use_pretrained=True, allow_weight_download=True, num_classes=NUM_CLASSES, freeze_backbone=False
    )
    if dropout_p > 0:
        model.classifier[0] = nn.Dropout(p=dropout_p, inplace=True)
    model.to(device)

    if diff_lr:
        optimizer = torch.optim.AdamW(
            [
                {"params": model.features.parameters(), "lr": 5e-5},
                {"params": model.classifier.parameters(), "lr": 3e-4},
            ],
            weight_decay=weight_decay,
        )
    else:
        optimizer = torch.optim.AdamW(model.parameters(), lr=1e-4, weight_decay=weight_decay)

    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=num_epochs)
    ce_criterion = nn.CrossEntropyLoss(weight=class_weights)

    out_path = Path(out_dir)
    out_path.mkdir(parents=True, exist_ok=True)
    ckpt_file = out_path / "efficientnet_b0_best.pt"

    best_val_loss = float("inf")
    best_epoch = 0
    bad_epochs = 0
    t0 = time.time()

    for epoch in range(1, num_epochs + 1):
        model.train()
        for x, y in train_loader:
            x, y = x.to(device), y.to(device)
            optimizer.zero_grad()
            logits = model(x)
            loss = ordinal_soft_ce_loss(logits, y, class_weights) if use_ordinal else ce_criterion(logits, y)
            loss.backward()
            optimizer.step()
        scheduler.step()

        model.eval()
        val_losses = []
        with torch.inference_mode():
            for x, y in val_loader:
                x, y = x.to(device), y.to(device)
                logits = model(x)
                vloss = ordinal_soft_ce_loss(logits, y, class_weights) if use_ordinal else ce_criterion(logits, y)
                val_losses.append(float(vloss.item()))
        mean_val_loss = float(np.mean(val_losses))
        if mean_val_loss < best_val_loss:
            best_val_loss = mean_val_loss
            best_epoch = epoch
            bad_epochs = 0
            torch.save(
                {
                    "model_state_dict": model.state_dict(),
                    "epoch": epoch,
                    "val_loss": round(best_val_loss, 4),
                    "class_mapping": {c: i for i, c in enumerate(CLASSES)},
                    "experiment": name,
                    "random_seed": seed,
                },
                ckpt_file,
            )
        else:
            bad_epochs += 1
            if bad_epochs >= patience:
                break

    dur = round(time.time() - t0, 2)
    ckpt = torch.load(ckpt_file, map_location=device, weights_only=False)
    model.load_state_dict(ckpt["model_state_dict"])
    val_y, val_logits = predict_logits(model, val_loader, device)
    val_probs = torch.softmax(torch.tensor(val_logits), dim=1).numpy()
    val_metrics = compute_metrics(val_y, np.argmax(val_probs, axis=1), val_probs)

    return {
        "name": name,
        "checkpoint": str(ckpt_file),
        "best_epoch": best_epoch,
        "best_val_loss": round(best_val_loss, 4),
        "duration_sec": dur,
        "val_metrics": val_metrics,
    }


def main() -> None:
    results = []
    results.append(run_experiment("expA_ordinal", True, False, 0.2, 1e-4, "ml/saved_models/efficientnet_b0_phase33_expA"))
    results.append(run_experiment("expB_diff_lr_reg", False, True, 0.4, 5e-4, "ml/saved_models/efficientnet_b0_phase33_expB"))
    results.append(run_experiment("expC_combined", True, True, 0.4, 5e-4, "ml/saved_models/efficientnet_b0_phase33_expC"))

    best = max(results, key=lambda r: (r["val_metrics"]["macro_f1"], r["val_metrics"]["accuracy"]))
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    cfg = EfficientNetTrainingConfig()
    splits = load_and_validate_manifest(cfg.manifest_path, verify_files_exist=True)
    val_loader = DataLoader(SatelliteIntensityDataset(splits["validation"], transform=build_transforms(224)), batch_size=16, shuffle=False)
    test_loader = DataLoader(SatelliteIntensityDataset(splits["test"], transform=build_transforms(224)), batch_size=16, shuffle=False)

    model, _ = build_efficientnet_b0(use_pretrained=False, num_classes=NUM_CLASSES, freeze_backbone=False)
    if "expB" in best["name"] or "expC" in best["name"]:
        model.classifier[0] = nn.Dropout(p=0.4, inplace=True)
    ckpt = torch.load(best["checkpoint"], map_location=device, weights_only=False)
    model.load_state_dict(ckpt["model_state_dict"])
    model.to(device).eval()

    val_y, val_logits = predict_logits(model, val_loader, device)
    temp = fit_temperature(val_logits, val_y)

    val_probs_uncal = torch.softmax(torch.tensor(val_logits), dim=1).numpy()
    val_probs_cal = torch.softmax(torch.tensor(val_logits) / temp, dim=1).numpy()

    test_y, test_logits = predict_logits(model, test_loader, device)
    test_probs_uncal = torch.softmax(torch.tensor(test_logits), dim=1).numpy()
    test_probs_cal = torch.softmax(torch.tensor(test_logits) / temp, dim=1).numpy()

    summary = {
        "experiments": results,
        "selected": best["name"],
        "selected_checkpoint": best["checkpoint"],
        "temperature": round(temp, 4),
        "val_uncalibrated": compute_metrics(val_y, np.argmax(val_probs_uncal, axis=1), val_probs_uncal),
        "val_calibrated": compute_metrics(val_y, np.argmax(val_probs_cal, axis=1), val_probs_cal),
        "test_uncalibrated": compute_metrics(test_y, np.argmax(test_probs_uncal, axis=1), test_probs_uncal),
        "test_calibrated": compute_metrics(test_y, np.argmax(test_probs_cal, axis=1), test_probs_cal),
    }
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
