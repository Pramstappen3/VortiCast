#!/usr/bin/env python3
"""Measure the strengthen/hold/weaken label, which is derived from the served 24-hour wind forecast.

Rules, fixed before the held-out storms were scored:
- The true label is "strengthen" or "weaken" when the wind changed by at least 10 kt in 24 hours,
  and "hold" otherwise. Winds are recorded in 5 kt steps, so smaller changes are mostly rounding.
- The forecast change needed for a label is chosen on the validation storms only, by macro F1.
- The label passes if, on the held-out storms, its macro F1 beats both simple rules ("always hold" and
  "the last 24 hours will repeat") with a 95% range above zero, and it points the wrong way in under
  10% of forecasts.

Run without --test to see validation results only.
"""

from __future__ import annotations

import argparse
import json
import sys
from datetime import timedelta
from pathlib import Path
from typing import Any

import joblib
import numpy as np

ML_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ML_ROOT))
sys.path.insert(0, str(ML_ROOT.parent / "ml-service"))

from app.ml.features import extract_features_from_sequence  # noqa: E402
from app.ml.gap_filling import fill_missing_readings  # noqa: E402
from src.evaluation.run_evaluation import (  # noqa: E402
    align_lead_time_samples,
    load_ibtracs_storms,
    storm_aware_holdout_split,
)
from src.training.train_v2 import split_train_val_storms  # noqa: E402

LABELS = ("weaken", "hold", "strengthen")
TRUE_CHANGE_KTS = 10.0
CUTOFFS_KTS = [float(c) for c in range(1, 13)]
MAX_WRONG_WAY = 0.10


def to_label(change: np.ndarray, cutoff: float) -> np.ndarray:
    """0 weaken, 1 hold, 2 strengthen."""
    return 1 + (change >= cutoff).astype(int) - (change <= -cutoff).astype(int)


def past_change(prefix: list[dict[str, Any]]) -> float:
    """Wind change over the last 24 hours, or 0 when it is not known."""
    now = prefix[-1]
    for row in reversed(prefix):
        age = now["timestamp_utc"] - row["timestamp_utc"]
        if age > timedelta(hours=25.5):
            break
        if age >= timedelta(hours=22.5) and row["wind_speed_kts"] is not None:
            return now["wind_speed_kts"] - row["wind_speed_kts"]
    return 0.0


def collect(storms: dict[str, list[dict[str, Any]]], sids: list[str], model: Any) -> dict[str, np.ndarray]:
    """One row per forecast whose current wind and wind 24 hours later were both recorded."""
    rows = []
    for sid in sids:
        for prefix, target in align_lead_time_samples(storms[sid], 24):
            now = prefix[-1]["wind_speed_kts"]
            if now is None or target["wind_speed_kts"] is None:
                continue
            # The same steps as the ML service, which rounds the forecast to 0.1 kt.
            features = extract_features_from_sequence(fill_missing_readings(prefix[-20:]), forecast_horizon_hours=24)
            forecast = round(float(model.predict(features)), 1)
            rows.append((sid, target["wind_speed_kts"] - now, forecast - now, past_change(prefix)))
    sid, true, forecast, past = zip(*rows, strict=True)
    return {"sid": np.array(sid), "true": np.array(true), "forecast": np.array(forecast), "past": np.array(past)}


def confusion(true: np.ndarray, predicted: np.ndarray) -> np.ndarray:
    return np.bincount(3 * true + predicted, minlength=9).reshape(3, 3)


def macro_f1(matrix: np.ndarray) -> float:
    total = matrix.sum(axis=0) + matrix.sum(axis=1)
    return float(np.mean(2 * np.diag(matrix) / np.maximum(total, 1)))


def describe(matrix: np.ndarray) -> dict[str, Any]:
    hits, said, happened = np.diag(matrix), matrix.sum(axis=0), matrix.sum(axis=1)
    return {
        "accuracy": round(float(hits.sum() / matrix.sum()), 4),
        "macro_f1": round(macro_f1(matrix), 4),
        "wrong_way": round(float((matrix[0, 2] + matrix[2, 0]) / matrix.sum()), 4),
        "right_when_said": {n: round(float(hits[i] / said[i]), 4) if said[i] else None for i, n in enumerate(LABELS)},
        "share_found": {n: round(float(hits[i] / happened[i]), 4) for i, n in enumerate(LABELS)},
        "times_said": dict(zip(LABELS, said.tolist(), strict=True)),
        "times_happened": dict(zip(LABELS, happened.tolist(), strict=True)),
        "confusion_true_by_predicted": matrix.tolist(),
    }


def f1_gain_range(sid: np.ndarray, true: np.ndarray, ours: np.ndarray, other: np.ndarray, draws: int = 5000) -> list[float]:
    """95% range of the macro F1 gain when whole storms are resampled, because one storm's forecasts are alike."""
    storms = np.unique(sid)
    a = np.array([confusion(true[sid == s], ours[sid == s]) for s in storms])
    b = np.array([confusion(true[sid == s], other[sid == s]) for s in storms])
    rng = np.random.default_rng(42)
    picks = rng.integers(0, len(storms), (draws, len(storms)))
    gains = [macro_f1(a[p].sum(axis=0)) - macro_f1(b[p].sum(axis=0)) for p in picks]
    return [round(float(q), 4) for q in np.percentile(gains, [2.5, 97.5])]


def score(data: dict[str, np.ndarray], cutoff: float) -> dict[str, Any]:
    true = to_label(data["true"], TRUE_CHANGE_KTS)
    ours = to_label(data["forecast"], cutoff)
    rules = {"always_hold": np.ones_like(true), "last_24h_repeats": to_label(data["past"], TRUE_CHANGE_KTS)}
    return {
        "forecasts": len(true),
        "storms": len(np.unique(data["sid"])),
        "label": describe(confusion(true, ours)),
        "simple_rules": {
            name: {**describe(confusion(true, r)), "label_f1_gain_95_range": f1_gain_range(data["sid"], true, ours, r)}
            for name, r in rules.items()
        },
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--dataset", type=Path, default=ML_ROOT / "data/processed/ibtracs_last3years_recovered.csv")
    parser.add_argument("--split-dataset", type=Path, default=ML_ROOT / "data/processed/ibtracs_last3years_clean.csv",
                        help="The data v2.0.0 was trained on, so the same storms stay held out.")
    parser.add_argument("--model", type=Path, default=ML_ROOT / "saved_models/baseline_intensity_model_v2.joblib")
    parser.add_argument("--test", action="store_true", help="Also score the held-out storms.")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()

    split = load_ibtracs_storms(args.split_dataset)
    earlier, test_sids = storm_aware_holdout_split(split)
    _, val_sids = split_train_val_storms(split, earlier)
    storms = load_ibtracs_storms(args.dataset)
    model = joblib.load(args.model)

    val = collect(storms, val_sids, model)
    val_true = to_label(val["true"], TRUE_CHANGE_KTS)
    by_cutoff = {c: round(macro_f1(confusion(val_true, to_label(val["forecast"], c))), 4) for c in CUTOFFS_KTS}
    cutoff = max(by_cutoff, key=by_cutoff.get)
    report = {
        "true_change_kts": TRUE_CHANGE_KTS, "forecast_cutoff_kts": cutoff,
        "validation_macro_f1_by_cutoff": by_cutoff, "validation": score(val, cutoff),
    }
    if args.test:
        test = score(collect(storms, test_sids, model), cutoff)
        report["test"] = test
        report["passed"] = bool(
            all(r["label_f1_gain_95_range"][0] > 0 for r in test["simple_rules"].values())
            and test["label"]["wrong_way"] < MAX_WRONG_WAY
        )
    text = json.dumps(report, indent=2)
    print(text)
    if args.output:
        args.output.write_text(text + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
