"""Tests for the T-number model of the live feed's images."""

import base64
import io

import numpy as np
import pytest
import torch
from fastapi.testclient import TestClient
from PIL import Image
from torch import nn
from torchvision import models

from app.api.endpoints import satellite
from app.main import app
from app.services.live_classifier import LiveClassifier


@pytest.fixture(scope="module")
def checkpoint(tmp_path_factory):
    torch.manual_seed(0)
    net = models.convnext_tiny(weights=None)
    net.classifier[-1] = nn.Linear(net.classifier[-1].in_features, 9)
    path = tmp_path_factory.mktemp("live") / "live.pt"
    torch.save({"backbone": "convnext_tiny", "state": {k: v.half() for k, v in net.state_dict().items()}}, path)
    return str(path)


def jpeg(a: np.ndarray) -> bytes:
    buffer = io.BytesIO()
    Image.fromarray(a).save(buffer, "PNG")
    return buffer.getvalue()


def test_a_southern_storm_is_mirrored(checkpoint):
    a = np.random.default_rng(0).integers(0, 255, (412, 412, 3), np.uint8)
    model = LiveClassifier(checkpoint)
    north = model.predict(jpeg(a), 15.0)
    south = model.predict(jpeg(a[::-1]), -15.0)
    assert north[0] == south[0]
    assert north[1] == pytest.approx(south[1], abs=1e-5)


def test_only_live_feed_images_go_to_the_live_model(checkpoint, monkeypatch):
    class Uploads:
        def predict(self, raw):
            return "T4", 0.5, "uploads", "1"

    monkeypatch.setattr(satellite, "get_satellite_classifier", Uploads)
    body = {"image_base64": base64.b64encode(jpeg(np.zeros((64, 64, 3), np.uint8))).decode()}

    def used(live, **extra):
        monkeypatch.setattr(satellite, "get_live_classifier", lambda: live)
        return TestClient(app).post("/ml/v1/satellite/classify", json=body | extra).json()["model_name"]

    assert used(LiveClassifier(checkpoint), live_feed_latitude=12.0) == "live_nasa_convnext_tiny"
    assert used(LiveClassifier(checkpoint)) == "uploads"
    assert used(LiveClassifier(""), live_feed_latitude=12.0) == "uploads"
