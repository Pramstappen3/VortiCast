"""Automated tests for Phase 9.3.8 reproducible training pipeline, split manifest, HPO, and evaluation comparison."""

import csv
import json
from datetime import UTC, datetime, timedelta
from pathlib import Path

import numpy as np
import pytest

from src.evaluation.evaluator import compare_evaluation_reports, evaluate_forecasts
from src.training.pipeline import (
    compute_sha256,
    run_reproducible_training,
    verify_dataset_checksum,
)


def _write_synthetic_ibtracs_csv(path: Path, n_storms: int = 12) -> Path:
    base_time = datetime(2023, 1, 1, 0, 0, tzinfo=UTC)
    with path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(["SID", "ISO_TIME", "LAT", "LON", "WMO_WIND", "WMO_PRES"])
        for s in range(n_storms):
            sid = f"2023_{s:03d}"
            start = base_time + timedelta(days=s * 10)
            for k in range(8):
                ts = (start + timedelta(hours=k * 6)).strftime("%Y-%m-%d %H:%M:%S")
                lat = 10.0 + s * 0.2 + k * 0.5
                lon = 120.0 + k * 0.6
                wind = 35.0 + k * 5.0 + (s % 3) * 2.0
                pres = 1002.0 - k * 3.0
                writer.writerow([sid, ts, f"{lat:.2f}", f"{lon:.2f}", f"{wind:.1f}", f"{pres:.1f}"])
    return path


def test_deterministic_training_split_isolation_and_hpo(tmp_path: Path) -> None:
    csv_path = _write_synthetic_ibtracs_csv(tmp_path / "ibtracs_fixture.csv", n_storms=12)
    sha = compute_sha256(csv_path)
    verify_dataset_checksum(csv_path, sha)

    with pytest.raises(ValueError, match="checksum mismatch"):
        verify_dataset_checksum(csv_path, "0" * 64)

    out1 = tmp_path / "run1"
    out2 = tmp_path / "run2"

    m1 = run_reproducible_training(
        dataset_path=csv_path,
        output_dir=out1,
        model_version="2.1.0-test",
        expected_dataset_sha256=sha,
        alphas=[0.1, 1.0, 10.0],
        random_seed=42,
        run_id="fixed_run_1",
    )
    m2 = run_reproducible_training(
        dataset_path=csv_path,
        output_dir=out2,
        model_version="2.1.0-test",
        expected_dataset_sha256=sha,
        alphas=[0.1, 1.0, 10.0],
        random_seed=42,
        run_id="fixed_run_2",
    )

    assert m1["status"] == "COMPLETED"
    assert m1["dataset_sha256"] == sha
    assert m1["validation_metrics"] == m2["validation_metrics"]
    assert m1["test_metrics"]["track_metrics"] == m2["test_metrics"]["track_metrics"]
    assert m1["test_metrics"]["intensity_metrics"] == m2["test_metrics"]["intensity_metrics"]
    assert m1["hyperparameters"]["selected_track_alpha"] == m2["hyperparameters"]["selected_track_alpha"]
    assert len(m1["hyperparameters"]["track_trials"]) == 3
    assert len(m1["hyperparameters"]["intensity_trials"]) == 3

    # Verify storm-level isolation across train / val / test
    sm = m1["split_manifest"]
    tr, va, te = set(sm["train_storm_ids"]), set(sm["val_storm_ids"]), set(sm["test_storm_ids"])
    assert tr.isdisjoint(va)
    assert tr.isdisjoint(te)
    assert va.isdisjoint(te)
    assert sm["train_storm_count"] + sm["val_storm_count"] + sm["test_storm_count"] == 12

    # Verify split manifest and training manifest files exist on disk
    assert (out1 / "split_manifest_fixed_run_1.json").is_file()
    saved_manifest = json.loads((out1 / "training_manifest_fixed_run_1.json").read_text(encoding="utf-8"))
    assert saved_manifest["artifact_manifest"]["track_artifact_sha256"] == compute_sha256(
        Path(saved_manifest["artifact_manifest"]["track_artifact_path"])
    )


def test_scaler_fit_on_training_only_and_failed_run_manifest(tmp_path: Path) -> None:
    import joblib

    csv_path = _write_synthetic_ibtracs_csv(tmp_path / "ibtracs_scaler.csv", n_storms=12)
    out = tmp_path / "out"
    manifest = run_reproducible_training(
        dataset_path=csv_path,
        output_dir=out,
        model_version="2.1.0-scaler",
        alphas=[1.0],
        run_id="scaler_run",
    )
    track_model = joblib.load(manifest["artifact_manifest"]["track_artifact_path"])
    # Scaler sample count n_samples_seen_ must equal training samples only, not total dataset samples
    assert int(track_model.scaler.n_samples_seen_) < manifest["dataset_row_count"]
    assert np.all(np.isfinite(track_model.scaler.mean_))

    # Failed run persists FAILED manifest
    bad_csv = tmp_path / "empty.csv"
    bad_csv.write_text("SID,ISO_TIME,LAT,LON\n", encoding="utf-8")
    with pytest.raises(ValueError):
        run_reproducible_training(
            dataset_path=bad_csv,
            output_dir=out,
            model_version="2.1.0-fail",
            run_id="failed_run",
        )
    failed = json.loads((out / "training_manifest_failed_run.json").read_text(encoding="utf-8"))
    assert failed["status"] == "FAILED"
    assert "error_summary" in failed


def test_comparable_evaluation_reports_enforces_dataset_and_horizon() -> None:
    r1 = evaluate_forecasts(
        [(10.0, 120.0), (11.0, 121.0)],
        [(10.1, 120.1), (11.1, 121.1)],
        [50.0, 60.0],
        [52.0, 58.0],
        model_name="BaselineRidgeTrackModel",
        model_version="1.0.0",
        dataset_name="IBTrACS",
        dataset_split="test",
        forecast_horizon_hours=24,
    )
    r2 = evaluate_forecasts(
        [(10.0, 120.0), (11.0, 121.0)],
        [(10.05, 120.05), (11.05, 121.05)],
        [50.0, 60.0],
        [51.0, 59.0],
        model_name="BaselineRidgeTrackModel",
        model_version="2.0.0",
        dataset_name="IBTrACS",
        dataset_split="test",
        forecast_horizon_hours=24,
    )
    comp = compare_evaluation_reports(r1, r2)
    assert comp["track_mean_error_km_delta"] < 0.0
    assert comp["wind_mae_kts_delta"] < 0.0

    r_diff_horizon = {**r2, "forecast_horizon_hours": 48}
    with pytest.raises(ValueError, match="forecast_horizon_hours"):
        compare_evaluation_reports(r1, r_diff_horizon)

    r_diff_dataset = {**r2, "dataset_name": "OTHER"}
    with pytest.raises(ValueError, match="different or missing datasets"):
        compare_evaluation_reports(r1, r_diff_dataset)

    with pytest.raises(ValueError, match="dataset_version"):
        compare_evaluation_reports(r1, {**r2, "dataset_version": "v04r01"})

    with pytest.raises(ValueError, match="dataset_sha256"):
        compare_evaluation_reports(r1, {**r2, "dataset_sha256": "a" * 64})

    with pytest.raises(ValueError, match="evaluation_method"):
        compare_evaluation_reports(r1, {**r2, "evaluation_method": "random_split"})

    with pytest.raises(ValueError, match="feature_configuration"):
        compare_evaluation_reports(r1, {**r2, "additional_metadata": {"feature_configuration": ["lat", "lon"]}})

    with pytest.raises(ValueError, match="evaluation_period"):
        compare_evaluation_reports(r1, {**r2, "additional_metadata": {"evaluation_period": "2020-2022"}})

    with pytest.raises(ValueError, match="track_sample_count"):
        compare_evaluation_reports(r1, {**r2, "track_sample_count": 0})

    with pytest.raises(ValueError, match="intensity_sample_count"):
        compare_evaluation_reports(r1, {**r2, "intensity_sample_count": 0})
