"""Tests for the T-number model of the live feed's images."""

import base64
import io
from datetime import UTC, datetime

import numpy as np
import pytest
import torch
from fastapi.testclient import TestClient
from PIL import Image
from torch import nn
from torchvision import models

from app.api.endpoints import satellite
from app.main import app
from app.ml import storm_series
from app.services.live_classifier import InfraredClassifier, LiveClassifier, class_of_wind, group_of_wind, with_history


@pytest.fixture(scope="module")
def checkpoint(tmp_path_factory):
    torch.manual_seed(0)
    net = models.convnext_tiny(weights=None)
    net.classifier[-1] = nn.Linear(net.classifier[-1].in_features, 9)
    path = tmp_path_factory.mktemp("live") / "live.pt"
    torch.save({"backbone": "convnext_tiny", "state": {k: v.half() for k, v in net.state_dict().items()}}, path)
    return str(path)


@pytest.fixture(scope="module")
def infrared_checkpoint(tmp_path_factory):
    torch.manual_seed(1)
    net = InfraredClassifier("")._build()
    path = tmp_path_factory.mktemp("infrared") / "infrared.pt"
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


def test_the_infrared_model_needs_both_images(checkpoint, infrared_checkpoint, monkeypatch):
    monkeypatch.setattr(satellite, "get_live_classifier", lambda: LiveClassifier(checkpoint))
    image = base64.b64encode(jpeg(np.zeros((64, 64, 3), np.uint8))).decode()
    body = {"image_base64": image, "live_feed_latitude": 12.0}

    def answer(paths, **extra):
        monkeypatch.setattr(satellite, "get_infrared_classifier", lambda: InfraredClassifier(paths))
        return TestClient(app).post("/ml/v1/satellite/classify", json=body | extra)

    assert answer(infrared_checkpoint, infrared_base64=image).json()["model_name"] == "live_nasa_infrared_convnext"
    assert answer(infrared_checkpoint).json()["model_name"] == "live_nasa_convnext_tiny"
    assert answer("", infrared_base64=image).json()["model_name"] == "live_nasa_convnext_tiny"
    assert answer(infrared_checkpoint, infrared_base64="AAAA").status_code == 422


def test_the_class_follows_from_the_wind():
    winds = [15, 24, 35, 50, 80, 100, 130, 160]
    assert [class_of_wind(w)[0] for w in winds] == ["T1.5", "T2", "T3", "T4", "T5", "T6", "T7", "T8"]
    assert all(0 < class_of_wind(w)[1] < 1 for w in range(0, 200, 5))
    assert class_of_wind(77)[1] > class_of_wind(64)[1]  # surer in the middle of a class than at its edge


def test_earlier_passes_are_averaged_and_newer_ones_count_more():
    assert with_history(50, []) == 50
    assert with_history(50, [(40, 100)]) == 50  # older than 36 hours
    assert with_history(50, [(0, 70)]) == pytest.approx(60)
    assert 50 < with_history(50, [(24, 70)]) < with_history(50, [(6, 70)]) < 60


def test_the_answer_keeps_the_estimate_of_the_image_alone(infrared_checkpoint, monkeypatch):
    monkeypatch.setattr(satellite, "get_infrared_classifier", lambda: InfraredClassifier(infrared_checkpoint))
    image = base64.b64encode(jpeg(np.zeros((64, 64, 3), np.uint8))).decode()
    body = {"image_base64": image, "infrared_base64": image, "live_feed_latitude": 12.0}

    def answer(**extra):
        return TestClient(app).post("/ml/v1/satellite/classify", json=body | extra).json()

    alone, strong = answer(), answer(earlier_winds=[{"hours_ago": 0.5, "wind_kts": 250}])
    assert alone["estimated_wind_kts"] == pytest.approx(strong["estimated_wind_kts"])
    assert strong["predicted_t_number"] > alone["predicted_t_number"]
    assert strong["storm_wind_kts"] > alone["storm_wind_kts"] == pytest.approx(alone["estimated_wind_kts"])
    assert strong["strength_group"] == group_of_wind(strong["storm_wind_kts"])[0]


def test_strength_groups_use_the_usual_limits():
    assert [group_of_wind(w)[0] for w in (-5, 33.9, 34, 63.9, 64, 95.9, 96, 160)] == [
        "Below storm strength", "Below storm strength", "Storm", "Storm", "Hurricane", "Hurricane", "Major hurricane", "Major hurricane"]
    assert all(0 < group_of_wind(w)[1] <= 1 for w in range(-10, 200, 5))


ADT_FILE = """=====  ADT-Version 9.1 =====
2026DEC03 081500  2.0 1006.0  30.0  2.0 2.0 2.0  NO LIMIT  OFF  OFF  -24.56 -42.63  CRVBND   N/A   N/A    -12.67  -70.94  FCST    MET7 21.9
2026DEC03 084500  0.0    0.0   0.0  0.0 0.0 0.0  N/A  N/A   99.99  99.99  LAND     N/A   N/A   -12.70  -70.90   FCST   MET7 21.9
2026DEC03 091500  4.5  980.0/ +0.0 / 77.0  4.5 4.6 4.7  NO LIMIT  OFF  OFF    5.10 -70.20  EYE/P    20 IR   N/A    -12.75  -70.80  ARCHER  MET7 21.9
Successfully completed listing"""


def test_adt_files_are_read_without_estimates_over_land():
    a = storm_series.read_adt(ADT_FILE)
    assert a.shape == (2, 13)
    assert a[0, 1:9].tolist() == [-12.67, 70.94, 2.0, 1006.0, 30.0, 2.0, 2.0, 2.0]
    assert a[1, 5] == 77 and a[1, 11] == 0 and a[1, 9:11].tolist() == [5.1, -70.2]
    assert storm_series.read_adt("404 Not Found").shape == (0, 13)


def test_series_inputs_use_nothing_from_later():
    adt = storm_series.read_adt(ADT_FILE)

    def inputs(hour, minute, passes=((0.0, 60.0),), table=adt):
        when = datetime(2026, 12, 3, hour, minute, tzinfo=UTC)
        return dict(zip(storm_series.INPUTS, storm_series.features(list(passes), table, -12.7, 70.9, when), strict=True))

    assert inputs(10, 0)["adt_wind"] == 77 and inputs(10, 0)["adt_age"] == pytest.approx(0.75)
    assert inputs(9, 30)["adt_wind"] == 30  # the estimate of 09:15 is not on the page yet
    assert np.isnan(inputs(8, 0)["adt_wind"]) and np.isnan(inputs(23, 0)["adt_wind"])  # none yet, or too old
    assert np.isnan(inputs(10, 0, table=None)["adt_wind"])
    f = inputs(10, 0, [(0.0, 60.0), (24, 40), (-3, 999), (90, 999)])
    assert (f["now"], f["highest"], f["count"], f["day_16_28"], f["abs_lat"]) == (60, 60, 2, 40, 12.7)


@pytest.fixture(scope="module")
def series_model(tmp_path_factory):
    """Trees that add 30 knots when there is an ADT estimate and nothing otherwise."""
    import joblib
    import xgboost as xgb

    x = np.zeros((200, len(storm_series.INPUTS)), np.float32)
    age = storm_series.INPUTS.index("adt_age")
    x[:100, age] = np.nan
    x[100:, age] = np.linspace(0, 12, 100)
    model = xgb.train({"learning_rate": 1, "base_score": 0, "reg_lambda": 0}, xgb.DMatrix(x, np.repeat([0.0, 30.0], 100)), 1)
    path = tmp_path_factory.mktemp("series") / "series.joblib"
    joblib.dump({"inputs": storm_series.INPUTS, "models": [model]}, path)
    return str(path)


def test_adt_is_added_when_place_and_time_are_known(infrared_checkpoint, series_model, monkeypatch):
    monkeypatch.setattr(satellite, "get_infrared_classifier", lambda: InfraredClassifier(infrared_checkpoint, series_model))
    asked = []
    monkeypatch.setattr(satellite, "storm_adt", lambda *a: asked.append(a) or storm_series.read_adt(ADT_FILE))
    image = base64.b64encode(jpeg(np.zeros((64, 64, 3), np.uint8))).decode()
    body = {"image_base64": image, "infrared_base64": image, "live_feed_latitude": -12.7}

    def answer(**extra):
        return TestClient(app).post("/ml/v1/satellite/classify", json=body | extra).json()

    old = answer()
    assert old["model_version"] == "3.1.0" and not asked
    new = answer(live_feed_longitude=70.9, captured_at_utc="2026-12-03T10:00:00Z")
    assert new["model_version"] == "4.0.0" and asked == [(datetime(2026, 12, 3, 10, tzinfo=UTC), -12.7, 70.9)]
    assert new["estimated_wind_kts"] == pytest.approx(old["estimated_wind_kts"])
    assert new["storm_wind_kts"] != pytest.approx(old["storm_wind_kts"])
