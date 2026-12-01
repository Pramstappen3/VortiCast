#!/usr/bin/env python3
"""Compare v1.0.0 and v2.0.0 baseline models on the identical 124-storm held-out test set."""

import json
import sys
from pathlib import Path

import joblib

ML_ROOT = Path(__file__).resolve().parents[2]
REPO_ROOT = ML_ROOT.parent
sys.path.insert(0, str(ML_ROOT))
sys.path.insert(0, str(REPO_ROOT / "ml-service"))

from app.ml.baseline import VersionedIntensityModel, VersionedTrackModel  # noqa: E402, F401
from app.ml.features import extract_features_from_sequence  # noqa: E402
from src.evaluation.evaluator import evaluate_forecasts, export_evaluation_report  # noqa: E402
from src.evaluation.run_evaluation import (  # noqa: E402
    align_lead_time_samples,
    load_ibtracs_storms,
    storm_aware_holdout_split,
)


def _eval_pair(track_model, intensity_model, eval_samples, dataset_name: str, horizon_hours: int, version: str):
    y_true_coords, y_pred_coords, y_true_winds, y_pred_winds = [], [], [], []
    for prefix, target in eval_samples:
        feat = extract_features_from_sequence(prefix, forecast_horizon_hours=horizon_hours)
        y_true_coords.append((target["latitude"], target["longitude"]))
        y_pred_coords.append(track_model.predict(feat))
        y_true_winds.append(target["wind_speed_kts"])
        y_pred_winds.append(intensity_model.predict(feat))

    return evaluate_forecasts(
        y_true_coords=y_true_coords,
        y_pred_coords=y_pred_coords,
        y_true_winds=y_true_winds,
        y_pred_winds=y_pred_winds,
        model_name=getattr(track_model, "name", "BaselineRidgeTrackModel"),
        model_version=version,
        dataset_name=dataset_name,
        dataset_split="test",
        forecast_horizon_hours=horizon_hours,
        limitations=[
            "Evaluated on identical 124-storm chronological holdout (2025-10-03 to 2026-11-20).",
            "IBTrACS WMO_WIND mixes 1-min and 10-min averaging periods across reporting agencies.",
        ],
    )


def main() -> int:
    dataset = ML_ROOT / "data" / "processed" / "ibtracs_last3years_clean.csv"
    models_dir = ML_ROOT / "saved_models"
    horizon_hours = 24

    storms = load_ibtracs_storms(dataset)
    _, test_sids = storm_aware_holdout_split(storms)
    eval_samples = []
    for sid in test_sids:
        eval_samples.extend(align_lead_time_samples(storms[sid], horizon_hours))

    t1 = joblib.load(models_dir / "baseline_track_model.joblib")
    i1 = joblib.load(models_dir / "baseline_intensity_model.joblib")
    t2 = joblib.load(models_dir / "baseline_track_model_v2.joblib")
    i2 = joblib.load(models_dir / "baseline_intensity_model_v2.joblib")

    r1 = _eval_pair(t1, i1, eval_samples, dataset.name, horizon_hours, "1.0.0")
    r2 = _eval_pair(t2, i2, eval_samples, dataset.name, horizon_hours, "2.0.0")

    out_v2 = export_evaluation_report(r2, output_dir=ML_ROOT / "evaluation_reports")
    print("v1.0.0:", json.dumps({"track": r1["track_metrics"], "intensity": r1["intensity_metrics"]}, indent=2))
    print("v2.0.0:", json.dumps({"track": r2["track_metrics"], "intensity": r2["intensity_metrics"]}, indent=2))
    print(f"Exported v2.0.0 report: {out_v2}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

