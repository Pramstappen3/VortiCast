#!/usr/bin/env python3
"""CLI runner for evaluating trained VortiCast models on held-out IBTrACS data."""

import argparse
import csv
import sys
from datetime import timedelta
from pathlib import Path
from typing import Any

import joblib

ML_ROOT = Path(__file__).resolve().parents[2]
REPO_ROOT = ML_ROOT.parent
sys.path.insert(0, str(ML_ROOT))
sys.path.insert(0, str(REPO_ROOT / "ml-service"))

from app.ml.features import extract_features_from_sequence, parse_to_utc  # noqa: E402
from src.evaluation.evaluator import evaluate_forecasts, export_evaluation_report  # noqa: E402


def load_ibtracs_storms(csv_path: Path) -> dict[str, list[dict[str, Any]]]:
    """Loads IBTrACS CSV rows grouped by storm ID and sorted chronologically."""
    storms: dict[str, list[dict[str, Any]]] = {}
    with csv_path.open("r", encoding="utf-8") as f:
        reader = csv.DictReader(f)
        for row in reader:
            sid = (row.get("SID") or row.get("storm_id") or "").strip()
            ts = (row.get("ISO_TIME") or row.get("timestamp_utc") or "").strip()
            lat_s = (row.get("LAT") or row.get("latitude") or "").strip()
            lon_s = (row.get("LON") or row.get("longitude") or "").strip()
            if not (sid and ts and lat_s and lon_s):
                continue
            try:
                parsed_ts = parse_to_utc(ts)
                lat = float(lat_s)
                lon = float(lon_s)
            except ValueError:
                continue
            wind_s = (row.get("WMO_WIND") or row.get("USA_WIND") or row.get("wind_speed_kts") or "").strip()
            pres_s = (row.get("WMO_PRES") or row.get("USA_PRES") or row.get("central_pressure_mb") or "").strip()
            storms.setdefault(sid, []).append({
                "timestamp_utc": parsed_ts,
                "latitude": lat,
                "longitude": lon,
                "wind_speed_kts": float(wind_s) if wind_s else None,
                "central_pressure_mb": float(pres_s) if pres_s else None,
            })

    for sid in storms:
        storms[sid].sort(key=lambda o: o["timestamp_utc"])
    return storms


def storm_aware_holdout_split(
    storms: dict[str, list[dict[str, Any]]],
    test_fraction: float = 0.3,
) -> tuple[list[str], list[str]]:
    """Splits storm IDs chronologically by storm start time without leaking a storm across splits."""
    ordered = sorted(storms.keys(), key=lambda sid: storms[sid][0]["timestamp_utc"])
    if len(ordered) < 2:
        return ordered, []
    n_test = max(1, int(round(len(ordered) * test_fraction)))
    return ordered[:-n_test], ordered[-n_test:]


def align_lead_time_samples(
    observations: list[dict[str, Any]],
    horizon_hours: int,
    tolerance_hours: float = 1.5,
) -> list[tuple[list[dict[str, Any]], dict[str, Any]]]:
    """Aligns observation prefixes (>=2 obs) with ground-truth observation at t + horizon_hours."""
    samples: list[tuple[list[dict[str, Any]], dict[str, Any]]] = []
    for i in range(1, len(observations)):
        target_time = observations[i]["timestamp_utc"] + timedelta(hours=horizon_hours)
        best_match = None
        best_diff = tolerance_hours
        for j in range(i + 1, len(observations)):
            diff = abs((observations[j]["timestamp_utc"] - target_time).total_seconds() / 3600.0)
            if diff <= best_diff:
                best_diff = diff
                best_match = observations[j]
        if best_match is not None:
            samples.append((observations[: i + 1], best_match))
    return samples


def main() -> int:
    parser = argparse.ArgumentParser(description="Evaluate VortiCast ML models on held-out IBTrACS data.")
    parser.add_argument("--dataset", type=Path, required=True, help="Path to IBTrACS CSV dataset")
    parser.add_argument("--models-dir", type=Path, default=ML_ROOT / "saved_models", help="Directory with .joblib models")
    parser.add_argument("--horizon-hours", type=int, default=24, help="Forecast lead time in hours")
    parser.add_argument("--output-dir", type=Path, default=ML_ROOT / "evaluation_reports", help="Output directory for JSON reports")
    parser.add_argument("--min-samples", type=int, default=10, help="Minimum evaluation samples required")
    args = parser.parse_args()

    if not args.dataset.is_file():
        print(f"[ERROR] Dataset not found: {args.dataset}", file=sys.stderr)
        return 1

    track_path = args.models_dir / "baseline_track_model.joblib"
    intensity_path = args.models_dir / "baseline_intensity_model.joblib"
    if not (track_path.is_file() and intensity_path.is_file()):
        print(f"[ERROR] Model artifacts missing in {args.models_dir}", file=sys.stderr)
        return 1

    storms = load_ibtracs_storms(args.dataset)
    _, test_sids = storm_aware_holdout_split(storms)
    if not test_sids:
        print("[ERROR] Insufficient storms for a held-out evaluation split (need >= 2 storms).", file=sys.stderr)
        return 1

    eval_samples: list[tuple[list[dict[str, Any]], dict[str, Any]]] = []
    for sid in test_sids:
        eval_samples.extend(align_lead_time_samples(storms[sid], args.horizon_hours))

    if len(eval_samples) < args.min_samples:
        print(
            f"[ERROR] Insufficient evaluation samples: found {len(eval_samples)}, minimum required is {args.min_samples}. "
            "Provide a larger IBTrACS dataset for statistically meaningful evaluation.",
            file=sys.stderr,
        )
        return 1

    track_model = joblib.load(track_path)
    intensity_model = joblib.load(intensity_path)

    y_true_coords, y_pred_coords, y_true_winds, y_pred_winds = [], [], [], []
    for prefix, target in eval_samples:
        features = extract_features_from_sequence(prefix, forecast_horizon_hours=args.horizon_hours)
        y_true_coords.append((target["latitude"], target["longitude"]))
        y_pred_coords.append(track_model.predict(features))
        y_true_winds.append(target["wind_speed_kts"])
        y_pred_winds.append(intensity_model.predict(features))

    report = evaluate_forecasts(
        y_true_coords=y_true_coords,
        y_pred_coords=y_pred_coords,
        y_true_winds=y_true_winds,
        y_pred_winds=y_pred_winds,
        model_name=getattr(track_model, "name", "BaselineRidgeTrackModel"),
        model_version=getattr(track_model, "version", "1.0.0"),
        dataset_name=args.dataset.name,
        dataset_split="test",
        forecast_horizon_hours=args.horizon_hours,
    )
    out_file = export_evaluation_report(report, output_dir=args.output_dir)
    print(f"[OK] Exported evaluation report: {out_file}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
