"""Automated tests for the standalone VortiCast ML Service (v1.0.0 & v2.0.0)."""

import shutil
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.api.endpoints import health as health_endpoint
from app.api.endpoints import predictions as predictions_endpoint
from app.core.config import Settings
from app.main import app
from app.ml.features import extract_features_from_sequence
from app.services.inference_service import InferenceService
from app.services.model_loader import ModelLoader

REAL_ARTIFACTS_DIR = Path(__file__).resolve().parents[2] / "ml" / "saved_models"

VALID_PAYLOAD = {
    "observations": [
        {
            "timestamp_utc": "2023-10-24T06:00:00Z",
            "latitude": 15.2,
            "longitude": -98.4,
            "wind_speed_kts": 65.0,
            "central_pressure_mb": 985.0,
        },
        {
            "timestamp_utc": "2023-10-24T12:00:00Z",
            "latitude": 15.8,
            "longitude": -99.1,
            "wind_speed_kts": 75.0,
            "central_pressure_mb": 978.0,
        },
    ],
    "forecast_horizon_hours": 24,
}


@pytest.fixture
def client() -> TestClient:
    return TestClient(app)


def test_default_config_selects_v2():
    cfg = Settings()
    assert cfg.VORTICAST_MODEL_VERSION == "2.0.0"


def test_unsupported_model_version_raises_clear_error():
    with pytest.raises(ValueError, match="Unsupported VORTICAST_MODEL_VERSION"):
        Settings(VORTICAST_MODEL_VERSION="9.9.9")
    with pytest.raises(ValueError, match="Unsupported VORTICAST_MODEL_VERSION"):
        ModelLoader(artifacts_dir=REAL_ARTIFACTS_DIR, model_version="3.0.0")


def test_health_degraded_when_artifacts_missing(client: TestClient, tmp_path: Path, monkeypatch: pytest.MonkeyPatch):
    loader = ModelLoader(artifacts_dir=tmp_path, model_version="1.0.0")
    monkeypatch.setattr(health_endpoint, "get_model_loader", lambda: loader)

    resp = client.get("/ml/v1/health")
    assert resp.status_code == 200
    data = resp.json()
    assert data["status"] == "degraded"
    assert data["configured_model_version"] == "1.0.0"
    assert data["track_model_available"] is False
    assert data["intensity_model_available"] is False


def test_v1_health_and_prediction(client: TestClient, monkeypatch: pytest.MonkeyPatch):
    loader = ModelLoader(artifacts_dir=REAL_ARTIFACTS_DIR, model_version="1.0.0")
    service = InferenceService(model_loader=loader)
    monkeypatch.setattr(health_endpoint, "get_model_loader", lambda: loader)
    monkeypatch.setattr(predictions_endpoint, "get_inference_service", lambda: service)

    h = client.get("/ml/v1/health")
    assert h.status_code == 200
    assert h.json()["status"] == "ok"
    assert h.json()["configured_model_version"] == "1.0.0"
    assert h.json()["track_model_version"] == "1.0.0"
    assert h.json()["intensity_model_version"] == "1.0.0"

    p = client.post("/ml/v1/predict", json=VALID_PAYLOAD)
    assert p.status_code == 200
    pdata = p.json()
    assert pdata["track_model_version"] == "1.0.0"
    assert pdata["intensity_model_version"] == "1.0.0"
    assert -90.0 <= pdata["predicted_latitude"] <= 90.0


def test_v2_health_and_prediction(client: TestClient, monkeypatch: pytest.MonkeyPatch):
    loader = ModelLoader(artifacts_dir=REAL_ARTIFACTS_DIR, model_version="2.0.0")
    service = InferenceService(model_loader=loader)
    monkeypatch.setattr(health_endpoint, "get_model_loader", lambda: loader)
    monkeypatch.setattr(predictions_endpoint, "get_inference_service", lambda: service)

    h = client.get("/ml/v1/health")
    assert h.status_code == 200
    assert h.json()["status"] == "ok"
    assert h.json()["configured_model_version"] == "2.0.0"
    assert h.json()["track_model_version"] == "2.0.0"
    assert h.json()["intensity_model_version"] == "2.0.0"

    p = client.post("/ml/v1/predict", json=VALID_PAYLOAD)
    assert p.status_code == 200
    pdata = p.json()
    assert pdata["track_model_version"] == "2.0.0"
    assert pdata["intensity_model_version"] == "2.0.0"
    assert -90.0 <= pdata["predicted_latitude"] <= 90.0
    assert pdata["predicted_wind_speed_kts"] >= 0.0


def test_missing_v2_track_or_intensity_artifact_fails_without_v1_fallback(
    client: TestClient, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
):
    # Copy v1 artifacts into tmp_path to prove v2 never silently falls back to v1
    shutil.copy2(REAL_ARTIFACTS_DIR / "baseline_track_model.joblib", tmp_path / "baseline_track_model.joblib")
    shutil.copy2(REAL_ARTIFACTS_DIR / "baseline_intensity_model.joblib", tmp_path / "baseline_intensity_model.joblib")
    shutil.copy2(REAL_ARTIFACTS_DIR / "baseline_intensity_model_v2.joblib", tmp_path / "baseline_intensity_model_v2.joblib")

    loader = ModelLoader(artifacts_dir=tmp_path, model_version="2.0.0")
    service = InferenceService(model_loader=loader)
    monkeypatch.setattr(predictions_endpoint, "get_inference_service", lambda: service)

    resp = client.post("/ml/v1/predict", json=VALID_PAYLOAD)
    assert resp.status_code == 503
    assert resp.json()["detail"]["error"] == "MODEL_NOT_AVAILABLE"


def test_corrupt_artifact_fails_clearly(client: TestClient, tmp_path: Path, monkeypatch: pytest.MonkeyPatch):
    (tmp_path / "baseline_track_model_v2.joblib").write_bytes(b"corrupt-pickle-bytes")
    (tmp_path / "baseline_intensity_model_v2.joblib").write_bytes(b"corrupt-pickle-bytes")

    loader = ModelLoader(artifacts_dir=tmp_path, model_version="2.0.0")
    service = InferenceService(model_loader=loader)
    monkeypatch.setattr(predictions_endpoint, "get_inference_service", lambda: service)

    resp = client.post("/ml/v1/predict", json=VALID_PAYLOAD)
    assert resp.status_code == 503
    assert resp.json()["detail"]["error"] == "MODEL_NOT_AVAILABLE"


def test_cannot_mix_v1_and_v2_artifacts(client: TestClient, tmp_path: Path, monkeypatch: pytest.MonkeyPatch):
    # Put a v1 track artifact under v2 filename to verify version check catches mismatch
    shutil.copy2(REAL_ARTIFACTS_DIR / "baseline_track_model.joblib", tmp_path / "baseline_track_model_v2.joblib")
    shutil.copy2(REAL_ARTIFACTS_DIR / "baseline_intensity_model_v2.joblib", tmp_path / "baseline_intensity_model_v2.joblib")

    loader = ModelLoader(
        artifacts_dir=tmp_path,
        model_version="2.0.0",
        expected_checksums={
            "track": ModelLoader.compute_file_sha256(tmp_path / "baseline_track_model_v2.joblib"),
            "intensity": ModelLoader.compute_file_sha256(tmp_path / "baseline_intensity_model_v2.joblib"),
        },
    )
    service = InferenceService(model_loader=loader)
    monkeypatch.setattr(predictions_endpoint, "get_inference_service", lambda: service)

    resp = client.post("/ml/v1/predict", json=VALID_PAYLOAD)
    assert resp.status_code == 503
    assert "expected model version '2.0.0'" in resp.json()["detail"]["message"]


def test_predict_rejects_insufficient_observations(client: TestClient):
    invalid_payload = {
        "observations": [VALID_PAYLOAD["observations"][0]],
        "forecast_horizon_hours": 24,
    }
    resp = client.post("/ml/v1/predict", json=invalid_payload)
    assert resp.status_code == 422


@pytest.mark.parametrize("hours", [6, 72])
def test_predict_rejects_unsupported_horizon(client: TestClient, hours: int):
    resp = client.post("/ml/v1/predict", json={**VALID_PAYLOAD, "forecast_horizon_hours": hours})
    assert resp.status_code == 422
    assert resp.json()["detail"][0]["loc"] == ["body", "forecast_horizon_hours"]


def test_predict_rejects_invalid_coordinates(client: TestClient):
    invalid_payload = {
        "observations": [
            {**VALID_PAYLOAD["observations"][0], "latitude": 120.0},
            VALID_PAYLOAD["observations"][1],
        ],
        "forecast_horizon_hours": 24,
    }
    resp = client.post("/ml/v1/predict", json=invalid_payload)
    assert resp.status_code == 422


def test_feature_extraction_unit():
    features = extract_features_from_sequence(VALID_PAYLOAD["observations"], forecast_horizon_hours=24)
    assert features["curr_lat"] == 15.8
    assert features["prev_lat"] == 15.2
    assert features["forecast_horizon_hours"] == 24.0
    assert features["distance_traveled_km"] > 0.0
