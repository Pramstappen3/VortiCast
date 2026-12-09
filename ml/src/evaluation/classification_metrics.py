"""Classification evaluation metrics for 8-class satellite cyclone intensity prediction."""

from __future__ import annotations

import csv
import json
from pathlib import Path
from typing import Any

from sklearn.metrics import accuracy_score, classification_report, confusion_matrix, f1_score, precision_recall_fscore_support

from src.models.efficientnet_b0 import SATELLITE_CLASSES


def compute_classification_metrics(
    y_true: list[int],
    y_pred: list[int],
    classes: tuple[str, ...] = SATELLITE_CLASSES,
) -> dict[str, Any]:
    """Compute accuracy, per-class P/R/F1, macro/weighted F1, and 8x8 confusion matrix."""
    if len(y_true) != len(y_pred):
        raise ValueError(f"Mismatched lengths: y_true ({len(y_true)}) != y_pred ({len(y_pred)})")

    labels = list(range(len(classes)))
    acc = float(accuracy_score(y_true, y_pred)) if y_true else 0.0
    macro_f1 = float(f1_score(y_true, y_pred, labels=labels, average="macro", zero_division=0)) if y_true else 0.0
    weighted_f1 = float(f1_score(y_true, y_pred, labels=labels, average="weighted", zero_division=0)) if y_true else 0.0

    prec, rec, f1, sup = precision_recall_fscore_support(
        y_true, y_pred, labels=labels, zero_division=0
    )
    per_class = {
        cls: {
            "precision": round(float(prec[i]), 4),
            "recall": round(float(rec[i]), 4),
            "f1_score": round(float(f1[i]), 4),
            "support": int(sup[i]),
        }
        for i, cls in enumerate(classes)
    }

    cm = confusion_matrix(y_true, y_pred, labels=labels).tolist()
    report_text = classification_report(
        y_true, y_pred, labels=labels, target_names=list(classes), zero_division=0
    )

    return {
        "sample_count": len(y_true),
        "classes": list(classes),
        "accuracy": round(acc, 4),
        "macro_f1": round(macro_f1, 4),
        "weighted_f1": round(weighted_f1, 4),
        "per_class": per_class,
        "confusion_matrix": cm,
        "classification_report": report_text,
    }


def export_classification_metrics(
    metrics: dict[str, Any],
    output_dir: str | Path,
    prefix: str = "efficientnet_b0_eval",
) -> tuple[Path, Path]:
    """Export classification metrics to JSON and per-class CSV."""
    out = Path(output_dir)
    out.mkdir(parents=True, exist_ok=True)
    json_path = out / f"{prefix}.json"
    csv_path = out / f"{prefix}_per_class.csv"

    json_path.write_text(json.dumps(metrics, indent=2), encoding="utf-8")
    with csv_path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=["class_label", "precision", "recall", "f1_score", "support"])
        writer.writeheader()
        for cls in metrics["classes"]:
            row = metrics["per_class"][cls]
            writer.writerow({"class_label": cls, **row})
    return json_path, csv_path
