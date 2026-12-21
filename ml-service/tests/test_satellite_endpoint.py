"""Tests for the ml-service satellite image classification endpoint."""

import base64

from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_satellite_classify_valid_png_returns_503_when_untrained() -> None:
    png_bytes = b"\x89PNG\r\n\x1a\n" + b"\x00" * 32
    payload = {"image_base64": base64.b64encode(png_bytes).decode("ascii"), "filename": "test.png"}
    resp = client.post("/ml/v1/satellite/classify", json=payload)
    assert resp.status_code == 503
    assert resp.json()["detail"]["error"] == "SATELLITE_MODEL_NOT_TRAINED"


def test_satellite_classify_rejects_invalid_signature() -> None:
    payload = {"image_base64": base64.b64encode(b"not-an-image").decode("ascii"), "filename": "bad.txt"}
    resp = client.post("/ml/v1/satellite/classify", json=payload)
    assert resp.status_code == 422
    assert resp.json()["detail"]["error"] == "INVALID_IMAGE"
