"""Unit tests for ml/src/evaluation/evaluator.py and run_evaluation.py."""

import json
from datetime import UTC, datetime, timedelta
from pathlib import Path

import pytest

from src.evaluation.evaluator import evaluate_forecasts, export_evaluation_report, haversine_distance_km
from src.evaluation.run_evaluation import align_lead_time_samples, storm_aware_holdout_split


def test_haversine_distance_km():
    assert haversine_distance_km(0.0, 0.0, 0.0, 0.0) == 0.0
    dist = haversine_distance_km(15.0, -98.0, 16.0, -99.0)
    assert 150.0 < dist < 160.0


def test_evaluate_forecasts_separate_counts_and_missing_values():
    report = evaluate_forecasts(
        y_true_coords=[(15.0, -98.0), (16.0, -99.0), (120.0, 0.0)],
        y_pred_coords=[(15.0, -98.0), (16.5, -99.5), (15.0, -98.0)],
        y_true_winds=[60.0, None, 80.0],
        y_pred_winds=[62.0, 70.0, 76.0],
        model_name="BaselineRidgeTrackModel",
        model_version="1.0.0",
        dataset_name="controlled_unit_test",
    )
    assert report["track_sample_count"] == 2
    assert report["intensity_sample_count"] == 2
    assert report["track_metrics"]["latitude_mae_deg"] == 0.25
    assert report["intensity_metrics"]["wind_mae_kts"] == 3.0
    assert report["intensity_metrics"]["wind_rmse_kts"] == 3.16


def test_evaluate_forecasts_mismatched_lengths_raises():
    with pytest.raises(ValueError, match="Mismatched coordinate lengths"):
        evaluate_forecasts([(10.0, 20.0)], [], [], [], model_name="M", model_version="1.0.0")


def test_evaluate_forecasts_empty_returns_nulls():
    report = evaluate_forecasts([], [], [], [], model_name="M", model_version="1.0.0")
    assert report["track_sample_count"] == 0
    assert report["intensity_sample_count"] == 0
    assert report["track_metrics"]["mean_error_km"] is None
    assert report["intensity_metrics"]["wind_mae_kts"] is None


def test_storm_aware_split_and_lead_time_alignment():
    t0 = datetime(2023, 10, 1, 0, 0, tzinfo=UTC)
    storms = {
        "S1": [{"timestamp_utc": t0 + timedelta(hours=6 * i), "latitude": 10.0 + i, "longitude": -90.0} for i in range(6)],
        "S2": [{"timestamp_utc": t0 + timedelta(days=10, hours=6 * i), "latitude": 12.0 + i, "longitude": -95.0} for i in range(6)],
    }
    train_sids, test_sids = storm_aware_holdout_split(storms)
    assert set(train_sids).isdisjoint(set(test_sids))
    assert test_sids == ["S2"]

    aligned = align_lead_time_samples(storms["S2"], horizon_hours=24)
    assert len(aligned) == 1
    prefix, target = aligned[0]
    assert len(prefix) == 2
    assert target["timestamp_utc"] == prefix[-1]["timestamp_utc"] + timedelta(hours=24)


def test_export_evaluation_report_unique_files(tmp_path: Path):
    r1 = evaluate_forecasts([(10.0, 20.0)], [(10.0, 20.0)], [50.0], [50.0], model_name="M", model_version="1.0.0")
    r2 = evaluate_forecasts([(10.0, 20.0)], [(10.1, 20.1)], [50.0], [52.0], model_name="M", model_version="1.0.0")

    p1 = export_evaluation_report(r1, output_dir=tmp_path)
    p2 = export_evaluation_report(r2, output_dir=tmp_path)
    assert p1.exists() and p2.exists() and p1 != p2
    loaded = json.loads(p1.read_text(encoding="utf-8"))
    assert loaded["evaluation_id"] == r1["evaluation_id"]
