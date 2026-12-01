#!/usr/bin/env python3
"""Train v2.0.0 baseline Ridge track and intensity models on NOAA IBTrACS data."""

import argparse
import hashlib
import json
import sys
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

import joblib
import numpy as np

ML_ROOT = Path(__file__).resolve().parents[2]
REPO_ROOT = ML_ROOT.parent
sys.path.insert(0, str(ML_ROOT))
sys.path.insert(0, str(REPO_ROOT / "ml-service"))

from app.ml.baseline import VersionedIntensityModel, VersionedTrackModel  # noqa: E402
from app.ml.features import FEATURE_NAMES, extract_features_from_sequence  # noqa: E402
from src.evaluation.evaluator import haversine_distance_km  # noqa: E402
from src.evaluation.run_evaluation import (  # noqa: E402
    align_lead_time_samples,
    load_ibtracs_storms,
    storm_aware_holdout_split,
)

ALPHAS = [0.01, 0.1, 1.0, 10.0, 50.0, 100.0, 500.0]


def split_train_val_storms(
    storms: dict[str, list[dict[str, Any]]],
    train_sids: list[str],
    val_fraction: float = 0.2,
) -> tuple[list[str], list[str]]:
    """Deterministic storm-aware chronological train/validation split inside the 288 earlier storms."""
    ordered = sorted(train_sids, key=lambda sid: storms[sid][0]["timestamp_utc"])
    n_val = max(1, int(round(len(ordered) * val_fraction)))
    return ordered[:-n_val], ordered[-n_val:]


def _build_track_xy(
    storms: dict[str, list[dict[str, Any]]],
    sids: list[str],
    horizon_hours: int,
) -> tuple[np.ndarray, np.ndarray, np.ndarray, list[dict[str, float]], list[tuple[float, float]]]:
    X_list, y_dlat, y_dlon, feats_list, targets = [], [], [], [], []
    for sid in sids:
        for prefix, target in align_lead_time_samples(storms[sid], horizon_hours):
            feat = extract_features_from_sequence(prefix, forecast_horizon_hours=horizon_hours)
            dlon = target["longitude"] - feat["curr_lon"]
            if dlon > 180.0:
                dlon -= 360.0
            elif dlon < -180.0:
                dlon += 360.0
            X_list.append([feat[k] for k in FEATURE_NAMES])
            y_dlat.append(target["latitude"] - feat["curr_lat"])
            y_dlon.append(dlon)
            feats_list.append(feat)
            targets.append((target["latitude"], target["longitude"]))
    return np.array(X_list, dtype=float), np.array(y_dlat, dtype=float), np.array(y_dlon, dtype=float), feats_list, targets


def _build_intensity_xy(
    storms: dict[str, list[dict[str, Any]]],
    sids: list[str],
    horizon_hours: int,
) -> tuple[np.ndarray, np.ndarray, list[dict[str, float]], list[float]]:
    X_list, y_dwind, feats_list, targets = [], [], [], []
    for sid in sids:
        for prefix, target in align_lead_time_samples(storms[sid], horizon_hours):
            if target["wind_speed_kts"] is None or prefix[-1]["wind_speed_kts"] is None:
                continue
            feat = extract_features_from_sequence(prefix, forecast_horizon_hours=horizon_hours)
            X_list.append([feat[k] for k in FEATURE_NAMES])
            y_dwind.append(float(target["wind_speed_kts"]) - feat["curr_wind_speed_kts"])
            feats_list.append(feat)
            targets.append(float(target["wind_speed_kts"]))
    return np.array(X_list, dtype=float), np.array(y_dwind, dtype=float), feats_list, targets


def _sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description="Train v2.0.0 baseline models on cleaned IBTrACS data.")
    parser.add_argument("--dataset", type=Path, default=ML_ROOT / "data" / "processed" / "ibtracs_last3years_clean.csv")
    parser.add_argument("--models-dir", type=Path, default=ML_ROOT / "saved_models")
    parser.add_argument("--horizon-hours", type=int, default=24)
    args = parser.parse_args()

    storms = load_ibtracs_storms(args.dataset)
    earlier_sids, test_sids = storm_aware_holdout_split(storms)
    train_sids, val_sids = split_train_val_storms(storms, earlier_sids, val_fraction=0.2)
    assert set(train_sids).isdisjoint(set(val_sids))
    assert set(earlier_sids).isdisjoint(set(test_sids))

    X_tr_t, y_dlat_tr, y_dlon_tr, _, _ = _build_track_xy(storms, train_sids, args.horizon_hours)
    _, _, _, val_feats_t, val_targets_t = _build_track_xy(storms, val_sids, args.horizon_hours)

    best_track_alpha = 1.0
    best_track_err = float("inf")
    for alpha in ALPHAS:
        m = VersionedTrackModel(alpha=alpha).fit(X_tr_t, y_dlat_tr, y_dlon_tr)
        preds = [m.predict(f) for f in val_feats_t]
        mean_err = float(np.mean([haversine_distance_km(t[0], t[1], p[0], p[1]) for t, p in zip(val_targets_t, preds, strict=True)]))
        if mean_err < best_track_err:
            best_track_err = mean_err
            best_track_alpha = alpha

    track_model = VersionedTrackModel(alpha=best_track_alpha).fit(X_tr_t, y_dlat_tr, y_dlon_tr)

    X_tr_i, y_dw_tr, _, _ = _build_intensity_xy(storms, train_sids, args.horizon_hours)
    _, _, val_feats_i, val_targets_i = _build_intensity_xy(storms, val_sids, args.horizon_hours)

    best_int_alpha = 1.0
    best_int_mae = float("inf")
    for alpha in ALPHAS:
        m = VersionedIntensityModel(alpha=alpha).fit(X_tr_i, y_dw_tr)
        preds = [m.predict(f) for f in val_feats_i]
        mae = float(np.mean([abs(p - t) for p, t in zip(preds, val_targets_i, strict=True)]))
        if mae < best_int_mae:
            best_int_mae = mae
            best_int_alpha = alpha

    intensity_model = VersionedIntensityModel(alpha=best_int_alpha).fit(X_tr_i, y_dw_tr)

    args.models_dir.mkdir(parents=True, exist_ok=True)
    track_path = args.models_dir / "baseline_track_model_v2.joblib"
    intensity_path = args.models_dir / "baseline_intensity_model_v2.joblib"
    joblib.dump(track_model, track_path)
    joblib.dump(intensity_model, intensity_path)

    ds_hash = _sha256(args.dataset)
    now_utc = datetime.now(UTC).isoformat()
    train_obs_count = sum(len(storms[s]) for s in train_sids)
    val_obs_count = sum(len(storms[s]) for s in val_sids)

    provenance = {
        "model_version": "2.0.0",
        "trained_at_utc": now_utc,
        "dataset_name": args.dataset.name,
        "dataset_version": "v04r01",
        "dataset_sha256": ds_hash,
        "training_storm_count": len(train_sids),
        "training_observation_count": train_obs_count,
        "validation_storm_count": len(val_sids),
        "validation_observation_count": val_obs_count,
        "held_out_test_storm_count": len(test_sids),
        "feature_definitions": FEATURE_NAMES,
        "preprocessing": "StandardScaler fitted strictly on training partition",
        "training_methodology": "Storm-aware chronological split (80% train / 20% val of earlier 288 storms); Ridge alpha tuned on val",
        "track_model": {
            "artifact": track_path.name,
            "name": track_model.name,
            "selected_alpha": best_track_alpha,
            "val_mean_track_error_km": round(best_track_err, 2),
            "target": "24h delta_lat, delta_lon (deg)",
        },
        "intensity_model": {
            "artifact": intensity_path.name,
            "name": intensity_model.name,
            "selected_alpha": best_int_alpha,
            "val_wind_mae_kts": round(best_int_mae, 2),
            "target": "24h delta_wind (knots, WMO_WIND/USA_WIND, missing excluded)",
            "limitations": "IBTrACS WMO_WIND mixes 1-min and 10-min averaging periods across reporting agencies.",
        },
    }
    meta_path = args.models_dir / "baseline_models_v2.meta.json"
    meta_path.write_text(json.dumps(provenance, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(provenance, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())

