"""Tests for Phase 9.3.5 environmental feature engineering in ml-service."""

from datetime import UTC, datetime, timedelta

import pytest
from fastapi.testclient import TestClient

from app.main import app
from app.ml.environmental_features import extract_environmental_features_batch


def _link(
    dataset_type: str,
    value: float | None,
    units: str | None,
    quality: str,
    spatial_method: str,
    temporal_method: str,
    dist_km: float | None,
    offset_hours: float | None,
    env_time: datetime | None,
    is_synthetic: bool = True,
    link_id: int = 1,
    dataset_id: int = 1,
) -> dict:
    return {
        "link_id": link_id,
        "dataset_id": dataset_id,
        "dataset_key": f"synthetic-{dataset_type.lower()}-fixture",
        "dataset_type": dataset_type,
        "source_name": "SYNTHETIC_TEST",
        "source_version": "1.0",
        "matched_value": value,
        "units": units,
        "spatial_method": spatial_method,
        "temporal_method": temporal_method,
        "match_quality": quality,
        "spatial_distance_km": dist_km,
        "temporal_offset_hours": offset_hours,
        "env_valid_time_utc": env_time,
        "is_synthetic": is_synthetic,
    }


def test_exact_kelvin_sst_and_tchp_complete_feature() -> None:
    t0 = datetime(2023, 9, 1, 12, 0, tzinfo=UTC)
    result = extract_environmental_features_batch(
        observations=[
            {
                "storm_observation_id": 101,
                "storm_observation_time_utc": t0,
                "links": [
                    _link("SST", 302.15, "K", "EXACT", "EXACT_GRID", "EXACT_TIMESTAMP", 0.0, 0.0, t0, link_id=1),
                    _link("TCHP", 85.4, "kJ/cm2", "EXACT", "EXACT_GRID", "EXACT_TIMESTAMP", 0.0, 0.0, t0, link_id=2, dataset_id=2),
                ],
            }
        ],
        historical_as_of_mode=True,
        allow_synthetic=True,
    )
    assert result["complete_count"] == 1
    assert result["partial_count"] == 0
    assert result["unavailable_count"] == 0
    feat = result["features"][0]
    assert feat["sst_c"] == pytest.approx(29.0)
    assert feat["sst_quality"] == "EXACT"
    assert feat["tchp_kj_cm2"] == pytest.approx(85.4)
    assert feat["tchp_quality"] == "EXACT"
    assert feat["feature_completeness"] == "COMPLETE"


def test_interpolated_approximate_and_partial_missing_never_zero() -> None:
    t0 = datetime(2023, 9, 2, 0, 0, tzinfo=UTC)
    result = extract_environmental_features_batch(
        observations=[
            {
                "storm_observation_id": 201,
                "storm_observation_time_utc": t0,
                "links": [
                    _link("SST", 28.25, "degC", "INTERPOLATED", "BILINEAR_INTERPOLATION", "EXACT_TIMESTAMP", 12.4, 0.0, t0),
                ],
            },
            {
                "storm_observation_id": 202,
                "storm_observation_time_utc": t0,
                "links": [
                    _link("TCHP", 62.0, "kJ/cm2", "APPROXIMATE", "NEAREST_NEIGHBOR", "NEAREST_TIMESTAMP", 24.5, -3.0, t0 - timedelta(hours=3), dataset_id=2),
                ],
            },
            {
                "storm_observation_id": 203,
                "storm_observation_time_utc": t0,
                "links": [
                    _link("SST", None, None, "UNAVAILABLE", "NONE", "NONE", None, None, None),
                ],
            },
        ],
        historical_as_of_mode=True,
        allow_synthetic=True,
    )
    assert result["partial_count"] == 2
    assert result["unavailable_count"] == 1

    f1, f2, f3 = result["features"]
    assert f1["sst_available"] is True
    assert f1["sst_quality"] == "INTERPOLATED"
    assert f1["tchp_available"] is False
    assert f1["tchp_kj_cm2"] is None
    assert f1["feature_completeness"] == "PARTIAL"

    assert f2["sst_available"] is False
    assert f2["sst_c"] is None
    assert f2["tchp_available"] is True
    assert f2["tchp_quality"] == "APPROXIMATE"
    assert f2["feature_completeness"] == "PARTIAL"

    assert f3["sst_c"] is None
    assert f3["tchp_kj_cm2"] is None
    assert f3["feature_completeness"] == "UNAVAILABLE"


def test_historical_as_of_rejects_future_even_if_exact_and_closer() -> None:
    t0 = datetime(2023, 9, 3, 6, 0, tzinfo=UTC)
    result = extract_environmental_features_batch(
        observations=[
            {
                "storm_observation_id": 301,
                "storm_observation_time_utc": t0,
                "links": [
                    # Future +1h EXACT link must be rejected in historical_as_of_mode
                    _link("SST", 31.0, "degC", "EXACT", "EXACT_GRID", "NEAREST_TIMESTAMP", 0.0, 1.0, t0 + timedelta(hours=1), link_id=10),
                    # Past -6h APPROXIMATE link must be selected instead
                    _link("SST", 27.8, "degC", "APPROXIMATE", "NEAREST_NEIGHBOR", "NEAREST_TIMESTAMP", 18.0, -6.0, t0 - timedelta(hours=6), link_id=11),
                ],
            }
        ],
        historical_as_of_mode=True,
        allow_synthetic=True,
    )
    assert result["future_observations_rejected"] == 1
    feat = result["features"][0]
    assert feat["sst_c"] == pytest.approx(27.8)
    assert feat["sst_quality"] == "APPROXIMATE"
    assert feat["sst_time_offset_hours"] == pytest.approx(-6.0)


def test_rejects_invalid_values_duplicates_and_disallowed_synthetic() -> None:
    t0 = datetime(2023, 9, 4, 0, 0, tzinfo=UTC)

    # Disallowed synthetic link raises ValueError
    with pytest.raises(ValueError, match="Synthetic"):
        extract_environmental_features_batch(
            observations=[{
                "storm_observation_id": 401,
                "storm_observation_time_utc": t0,
                "links": [_link("SST", 28.0, "degC", "EXACT", "EXACT_GRID", "EXACT_TIMESTAMP", 0.0, 0.0, t0, is_synthetic=True)],
            }],
            allow_synthetic=False,
        )

    # Duplicate storm_observation_id raises ValueError
    with pytest.raises(ValueError, match="Duplicate"):
        extract_environmental_features_batch(
            observations=[
                {"storm_observation_id": 401, "storm_observation_time_utc": t0, "links": []},
                {"storm_observation_id": 401, "storm_observation_time_utc": t0, "links": []},
            ],
            allow_synthetic=False,
        )

    # Out-of-bounds / NaN values are rejected rather than persisted
    res = extract_environmental_features_batch(
        observations=[{
            "storm_observation_id": 402,
            "storm_observation_time_utc": t0,
            "links": [
                _link("SST", 99.0, "degC", "EXACT", "EXACT_GRID", "EXACT_TIMESTAMP", 0.0, 0.0, t0, is_synthetic=True),
                _link("TCHP", float("nan"), "kJ/cm2", "EXACT", "EXACT_GRID", "EXACT_TIMESTAMP", 0.0, 0.0, t0, is_synthetic=True),
            ],
        }],
        allow_synthetic=True,
    )
    assert res["invalid_observations_rejected"] == 2
    assert res["unavailable_count"] == 1
    assert res["features"][0]["sst_c"] is None
    assert res["features"][0]["tchp_kj_cm2"] is None


def test_fastapi_environmental_features_endpoint_contract() -> None:
    client = TestClient(app)
    resp = client.post(
        "/ml/v1/features/environmental",
        json={
            "feature_version": "1.0.0",
            "historical_as_of_mode": True,
            "allow_synthetic": True,
            "observations": [
                {
                    "storm_observation_id": 501,
                    "storm_observation_time_utc": "2023-09-05T12:00:00Z",
                    "links": [
                        {
                            "link_id": 1,
                            "dataset_id": 1,
                            "dataset_key": "synthetic-sst",
                            "dataset_type": "SST",
                            "source_name": "SYNTHETIC",
                            "source_version": "1.0",
                            "matched_value": 28.75,
                            "units": "degC",
                            "spatial_method": "EXACT_GRID",
                            "temporal_method": "EXACT_TIMESTAMP",
                            "match_quality": "EXACT",
                            "spatial_distance_km": 0.0,
                            "temporal_offset_hours": 0.0,
                            "env_valid_time_utc": "2023-09-05T12:00:00Z",
                            "is_synthetic": True,
                        }
                    ],
                }
            ],
        },
    )
    assert resp.status_code == 200
    data = resp.json()
    assert data["observations_evaluated"] == 1
    assert data["partial_count"] == 1
    assert data["features"][0]["sst_c"] == pytest.approx(28.75)
    assert data["features"][0]["tchp_kj_cm2"] is None

    bad = client.post(
        "/ml/v1/features/environmental",
        json={
            "allow_synthetic": False,
            "observations": [
                {
                    "storm_observation_id": 502,
                    "storm_observation_time_utc": "2023-09-05T12:00:00Z",
                    "links": [
                        {
                            "dataset_type": "SST",
                            "matched_value": 28.0,
                            "units": "degC",
                            "match_quality": "EXACT",
                            "env_valid_time_utc": "2023-09-05T12:00:00Z",
                            "is_synthetic": True,
                        }
                    ],
                }
            ],
        },
    )
    assert bad.status_code == 422
