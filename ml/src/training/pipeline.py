"""Reproducible ML training pipeline with split manifests, deterministic HPO, and artifact checksums."""

from __future__ import annotations

import csv
import hashlib
import json
import platform
import subprocess
import sys
import time
import uuid
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

import joblib
import numpy as np
import sklearn

ML_ROOT = Path(__file__).resolve().parents[2]
REPO_ROOT = ML_ROOT.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))
if str(REPO_ROOT / "ml-service") not in sys.path:
    sys.path.insert(0, str(REPO_ROOT / "ml-service"))

from app.ml.baseline import VersionedIntensityModel, VersionedTrackModel  # noqa: E402
from app.ml.features import FEATURE_NAMES, extract_features_from_sequence, parse_to_utc  # noqa: E402
from src.evaluation.evaluator import evaluate_forecasts, haversine_distance_km  # noqa: E402
from src.evaluation.run_evaluation import align_lead_time_samples, storm_aware_holdout_split  # noqa: E402

DEFAULT_ALPHAS = [0.01, 0.1, 1.0, 10.0, 50.0, 100.0, 500.0]


def compute_sha256(path: Path) -> str:
    """Compute hex SHA-256 digest of a file."""
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def verify_dataset_checksum(path: Path, expected_sha256: str) -> None:
    """Verify dataset file matches expected SHA-256 checksum."""
    actual = compute_sha256(path)
    if actual.lower() != expected_sha256.strip().lower():
        raise ValueError(f"Dataset checksum mismatch for {path.name}: expected {expected_sha256}, got {actual}")


def _get_git_commit() -> str | None:
    try:
        res = subprocess.run(
            ["git", "rev-parse", "--short", "HEAD"],
            cwd=str(REPO_ROOT),
            capture_output=True,
            text=True,
            check=True,
        )
        return res.stdout.strip() or None
    except Exception:
        return None


def load_dataset_with_audit(csv_path: Path) -> tuple[dict[str, list[dict[str, Any]]], dict[str, Any]]:
    """Load IBTrACS-style CSV while recording total rows, valid rows, and exclusion reasons."""
    storms: dict[str, list[dict[str, Any]]] = {}
    total_rows = 0
    valid_rows = 0
    excluded_reasons: dict[str, int] = {
        "missing_required_fields": 0,
        "invalid_numeric_or_timestamp": 0,
        "storms_with_insufficient_obs": 0,
    }

    with csv_path.open("r", encoding="utf-8") as f:
        reader = csv.DictReader(f)
        for row in reader:
            total_rows += 1
            sid = (row.get("SID") or row.get("storm_id") or "").strip()
            ts = (row.get("ISO_TIME") or row.get("timestamp_utc") or "").strip()
            lat_s = (row.get("LAT") or row.get("latitude") or "").strip()
            lon_s = (row.get("LON") or row.get("longitude") or "").strip()
            if not (sid and ts and lat_s and lon_s):
                excluded_reasons["missing_required_fields"] += 1
                continue
            try:
                parsed_ts = parse_to_utc(ts)
                lat = float(lat_s)
                lon = float(lon_s)
            except ValueError:
                excluded_reasons["invalid_numeric_or_timestamp"] += 1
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
            valid_rows += 1

    eligible_storms: dict[str, list[dict[str, Any]]] = {}
    for sid, obs in storms.items():
        if len(obs) < 2:
            excluded_reasons["storms_with_insufficient_obs"] += 1
            continue
        obs.sort(key=lambda o: o["timestamp_utc"])
        eligible_storms[sid] = obs

    audit = {
        "total_rows": total_rows,
        "valid_rows": valid_rows,
        "eligible_storm_count": len(eligible_storms),
        "excluded_reasons": excluded_reasons,
        "missing_value_policy": "preserve_null_and_exclude_missing_wind_targets",
    }
    return eligible_storms, audit


def create_split_manifest(
    storms: dict[str, list[dict[str, Any]]],
    dataset_name: str,
    dataset_version: str,
    dataset_sha256: str,
    test_fraction: float = 0.3,
    val_fraction: float = 0.2,
) -> dict[str, Any]:
    """Create a storm-isolated chronological train/val/test split manifest."""
    earlier_sids, test_sids = storm_aware_holdout_split(storms, test_fraction=test_fraction)
    ordered_earlier = sorted(earlier_sids, key=lambda sid: storms[sid][0]["timestamp_utc"])
    if len(ordered_earlier) < 2:
        raise ValueError("At least 2 non-test storms are required to create train and validation splits.")
    n_val = max(1, int(round(len(ordered_earlier) * val_fraction)))
    train_sids = ordered_earlier[:-n_val]
    val_sids = ordered_earlier[-n_val:]

    # Enforce strict storm-level isolation & chronological non-leakage
    assert set(train_sids).isdisjoint(set(val_sids))
    assert set(train_sids).isdisjoint(set(test_sids))
    assert set(val_sids).isdisjoint(set(test_sids))

    if train_sids and val_sids:
        assert storms[train_sids[-1]][0]["timestamp_utc"] <= storms[val_sids[0]][0]["timestamp_utc"]
    if val_sids and test_sids:
        assert storms[val_sids[-1]][0]["timestamp_utc"] <= storms[test_sids[0]][0]["timestamp_utc"]

    return {
        "dataset_name": dataset_name,
        "dataset_version": dataset_version,
        "dataset_sha256": dataset_sha256,
        "split_strategy": "storm_aware_chronological_holdout",
        "test_fraction": test_fraction,
        "val_fraction_of_earlier": val_fraction,
        "train_storm_count": len(train_sids),
        "val_storm_count": len(val_sids),
        "test_storm_count": len(test_sids),
        "train_storm_ids": train_sids,
        "val_storm_ids": val_sids,
        "test_storm_ids": test_sids,
    }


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
    return (
        np.array(X_list, dtype=float),
        np.array(y_dlat, dtype=float),
        np.array(y_dlon, dtype=float),
        feats_list,
        targets,
    )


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


def run_reproducible_training(
    *,
    dataset_path: Path,
    output_dir: Path,
    model_version: str = "2.1.0-rc1",
    dataset_name: str = "IBTrACS",
    dataset_version: str = "v04r01",
    expected_dataset_sha256: str | None = None,
    horizon_hours: int = 24,
    alphas: list[float] | None = None,
    random_seed: int = 42,
    run_id: str | None = None,
) -> dict[str, Any]:
    """Execute a reproducible, manifested training run without altering production v1/v2 artifacts."""
    t_start = time.monotonic()
    started_at = datetime.now(UTC)
    resolved_run_id = run_id or f"train_{started_at.strftime('%Y%m%dT%H%M%SZ')}_{uuid.uuid4().hex[:8]}"
    search_alphas = list(alphas or DEFAULT_ALPHAS)
    output_dir.mkdir(parents=True, exist_ok=True)

    np.random.seed(random_seed)
    dataset_sha256 = compute_sha256(dataset_path)
    if expected_dataset_sha256 is not None:
        verify_dataset_checksum(dataset_path, expected_dataset_sha256)

    manifest_base: dict[str, Any] = {
        "run_id": resolved_run_id,
        "model_family": "BaselineRidge",
        "model_version": model_version,
        "started_at_utc": started_at.isoformat().replace("+00:00", "Z"),
        "dataset_name": dataset_name,
        "dataset_version": dataset_version,
        "dataset_sha256": dataset_sha256,
        "forecast_horizon_hours": horizon_hours,
        "random_seed": random_seed,
        "feature_names": list(FEATURE_NAMES),
        "target_variables": ["delta_lat_deg", "delta_lon_deg", "delta_wind_kts"],
        "preprocessing_config": {
            "scaler": "StandardScaler(fit_on_train_only=True)",
            "lead_time_tolerance_hours": 1.5,
        },
        "python_version": platform.python_version(),
        "library_versions": {
            "numpy": np.__version__,
            "scikit_learn": sklearn.__version__,
            "joblib": joblib.__version__,
        },
        "git_commit": _get_git_commit(),
    }

    try:
        storms, data_audit = load_dataset_with_audit(dataset_path)
        split_manifest = create_split_manifest(
            storms, dataset_name=dataset_name, dataset_version=dataset_version, dataset_sha256=dataset_sha256
        )
        split_manifest["data_audit"] = data_audit

        train_sids = split_manifest["train_storm_ids"]
        val_sids = split_manifest["val_storm_ids"]
        test_sids = split_manifest["test_storm_ids"]

        # 1. Track HPO strictly on validation set (scaler fit on train_sids only)
        X_tr_t, y_dlat_tr, y_dlon_tr, _, _ = _build_track_xy(storms, train_sids, horizon_hours)
        _, _, _, val_feats_t, val_targets_t = _build_track_xy(storms, val_sids, horizon_hours)
        if len(X_tr_t) == 0 or len(val_feats_t) == 0:
            raise ValueError("Insufficient track samples in train or validation split.")

        track_trials = []
        best_track_alpha = search_alphas[0]
        best_track_val_err = float("inf")
        for alpha in search_alphas:
            candidate = VersionedTrackModel(alpha=alpha)
            candidate.version = model_version
            candidate.fit(X_tr_t, y_dlat_tr, y_dlon_tr)
            preds = [candidate.predict(f) for f in val_feats_t]
            val_err = float(
                np.mean([haversine_distance_km(t[0], t[1], p[0], p[1]) for t, p in zip(val_targets_t, preds, strict=True)])
            )
            track_trials.append({"alpha": alpha, "val_mean_error_km": round(val_err, 4)})
            if val_err < best_track_val_err:
                best_track_val_err = val_err
                best_track_alpha = alpha

        track_model = VersionedTrackModel(alpha=best_track_alpha)
        track_model.version = model_version
        track_model.fit(X_tr_t, y_dlat_tr, y_dlon_tr)

        # 2. Intensity HPO strictly on validation set (scaler fit on train_sids only)
        X_tr_i, y_dw_tr, _, _ = _build_intensity_xy(storms, train_sids, horizon_hours)
        _, _, val_feats_i, val_targets_i = _build_intensity_xy(storms, val_sids, horizon_hours)
        if len(X_tr_i) == 0 or len(val_feats_i) == 0:
            raise ValueError("Insufficient intensity samples in train or validation split.")

        intensity_trials = []
        best_int_alpha = search_alphas[0]
        best_int_val_rmse = float("inf")
        for alpha in search_alphas:
            candidate_i = VersionedIntensityModel(alpha=alpha)
            candidate_i.version = model_version
            candidate_i.fit(X_tr_i, y_dw_tr)
            preds_i = [candidate_i.predict(f) for f in val_feats_i]
            val_rmse = float(
                np.sqrt(np.mean([(t - p) ** 2 for t, p in zip(val_targets_i, preds_i, strict=True)]))
            )
            intensity_trials.append({"alpha": alpha, "val_wind_rmse_kts": round(val_rmse, 4)})
            if val_rmse < best_int_val_rmse:
                best_int_val_rmse = val_rmse
                best_int_alpha = alpha

        intensity_model = VersionedIntensityModel(alpha=best_int_alpha)
        intensity_model.version = model_version
        intensity_model.fit(X_tr_i, y_dw_tr)

        # 3. Held-out test evaluation (never used in HPO)
        y_true_coords, y_pred_coords, y_true_winds, y_pred_winds = [], [], [], []
        for sid in test_sids:
            for prefix, target in align_lead_time_samples(storms[sid], horizon_hours):
                feat = extract_features_from_sequence(prefix, forecast_horizon_hours=horizon_hours)
                y_true_coords.append((target["latitude"], target["longitude"]))
                y_pred_coords.append(track_model.predict(feat))
                y_true_winds.append(target["wind_speed_kts"])
                y_pred_winds.append(intensity_model.predict(feat))

        test_eval = evaluate_forecasts(
            y_true_coords=y_true_coords,
            y_pred_coords=y_pred_coords,
            y_true_winds=y_true_winds,
            y_pred_winds=y_pred_winds,
            model_name=track_model.name,
            model_version=model_version,
            dataset_name=dataset_name,
            dataset_split="test",
            evaluation_method="storm_aware_chronological_holdout",
            forecast_horizon_hours=horizon_hours,
        )
        test_eval["dataset_version"] = dataset_version
        test_eval["dataset_sha256"] = dataset_sha256

        # 4. Save artifacts + manifests to output_dir
        track_path = output_dir / f"baseline_track_model_{model_version}.joblib"
        intensity_path = output_dir / f"baseline_intensity_model_{model_version}.joblib"
        joblib.dump(track_model, track_path)
        joblib.dump(intensity_model, intensity_path)

        track_sha = compute_sha256(track_path)
        intensity_sha = compute_sha256(intensity_path)

        split_manifest_path = output_dir / f"split_manifest_{resolved_run_id}.json"
        split_manifest_path.write_text(json.dumps(split_manifest, indent=2), encoding="utf-8")

        completed_at = datetime.now(UTC)
        duration_sec = round(time.monotonic() - t_start, 4)

        manifest = {
            **manifest_base,
            "status": "COMPLETED",
            "completed_at_utc": completed_at.isoformat().replace("+00:00", "Z"),
            "duration_seconds": duration_sec,
            "dataset_row_count": data_audit["total_rows"],
            "storm_count": data_audit["eligible_storm_count"],
            "train_storm_count": split_manifest["train_storm_count"],
            "val_storm_count": split_manifest["val_storm_count"],
            "test_storm_count": split_manifest["test_storm_count"],
            "hyperparameters": {
                "search_space_alphas": search_alphas,
                "selected_track_alpha": best_track_alpha,
                "selected_intensity_alpha": best_int_alpha,
                "selection_rationale": "Minimized validation mean_error_km for track and wind_rmse_kts for intensity; test set excluded from HPO.",
                "track_trials": track_trials,
                "intensity_trials": intensity_trials,
            },
            "validation_metrics": {
                "track_mean_error_km": round(best_track_val_err, 4),
                "intensity_wind_rmse_kts": round(best_int_val_rmse, 4),
            },
            "test_metrics": test_eval,
            "split_manifest": split_manifest,
            "artifact_manifest": {
                "track_artifact_path": str(track_path),
                "track_artifact_sha256": track_sha,
                "intensity_artifact_path": str(intensity_path),
                "intensity_artifact_sha256": intensity_sha,
            },
        }
        manifest_path = output_dir / f"training_manifest_{resolved_run_id}.json"
        manifest_path.write_text(json.dumps(manifest, indent=2), encoding="utf-8")
        return manifest
    except Exception as exc:
        completed_at = datetime.now(UTC)
        failed_manifest = {
            **manifest_base,
            "status": "FAILED",
            "completed_at_utc": completed_at.isoformat().replace("+00:00", "Z"),
            "duration_seconds": round(time.monotonic() - t_start, 4),
            "error_summary": str(exc),
        }
        (output_dir / f"training_manifest_{resolved_run_id}.json").write_text(
            json.dumps(failed_manifest, indent=2), encoding="utf-8"
        )
        raise
