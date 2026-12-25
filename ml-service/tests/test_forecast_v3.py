"""Tests for the v3 forecast: inputs, GFS timing, fallback, and explanations that add up."""

from datetime import UTC, datetime, timedelta
from pathlib import Path

import httpx
import numpy as np
import pytest

from app.ml import ecmwf
from app.ml.features_v3 import gfs_features, history_features, move, offset
from app.ml.gfs import FIELDS, HALF, cut, run_for
from app.schemas.prediction_request import PredictionRequest
from app.services import inference_service, weather
from app.services.inference_service import InferenceService
from app.services.model_loader import ModelLoader

MODELS = Path(__file__).resolve().parents[2] / "ml" / "saved_models"
needs_model = pytest.mark.skipif(not (MODELS / "forecast_v3_1.joblib").is_file(), reason="model file is not in Git")
START = datetime(2025, 9, 1, tzinfo=UTC)


def track(n: int = 9, lon: float = 130.0, wind: float | None = 60.0) -> list[dict]:
    return [{
        "timestamp_utc": START + timedelta(hours=6 * i), "latitude": 15 + 0.5 * i,
        "longitude": (lon - 0.8 * i + 180) % 360 - 180, "wind_speed_kts": wind, "central_pressure_mb": 980.0,
    } for i in range(n)]


def calm_patch(low: tuple[int, int]) -> np.ndarray:
    """Still air with a round low that moves `low` cells (north, east) every 12 hours."""
    size = 2 * HALF + 1
    patch = np.zeros((3, len(FIELDS), size, size), np.float32)
    patch[:, FIELDS.index("RH:700 mb")] = 70
    patch[:, FIELDS.index("TMP:surface")] = 302
    y, x = np.mgrid[-HALF : HALF + 1, -HALF : HALF + 1]
    for k in range(3):
        patch[k, 0] = 10 - 25 * np.exp(-((y - k * low[0]) ** 2 + (x - k * low[1]) ** 2) / 4)
    return patch


def ecmwf_patch() -> np.ndarray:
    """AIFS moves the low 8 cells north and 4 west (2 and 1 degrees) every 12 hours. IFS has no data."""
    patch = np.full((2, 3, 2 * ecmwf.HALF + 1, 2 * ecmwf.HALF + 1), np.nan, np.float32)
    y, x = np.mgrid[-ecmwf.HALF : ecmwf.HALF + 1, -ecmwf.HALF : ecmwf.HALF + 1]
    for k in range(3):
        patch[0, k] = 10 - 25 * np.exp(-((y - 8 * k) ** 2 + (x + 4 * k) ** 2) / 40)
    return patch


def test_the_storm_is_followed_through_the_ecmwf_forecast():
    f = ecmwf.ecmwf_features(ecmwf_patch(), 15.0, 130.0, -9.0, 18.0)
    assert f["aifs_dy24"] == pytest.approx(4 * 111.2, abs=15)
    assert f["aifs_dx24"] == pytest.approx(-2 * 111.2 * np.cos(np.radians(15)), abs=15)
    assert np.isnan(f["ifs_dx24"])


def test_ecmwf_runs_were_published_before_the_forecast():
    for hour in range(0, 24, 3):
        now = START + timedelta(hours=hour)
        assert now - ecmwf.run_for("aifs", now) >= timedelta(hours=6)
        assert now - ecmwf.run_for("ifs", now) >= timedelta(hours=12)


def test_a_forecast_only_uses_a_run_that_was_published():
    for hour in range(24):
        now = START + timedelta(hours=hour)
        run, age = run_for(now)
        assert run.hour % 6 == 0
        assert 6 <= age < 12 and run + timedelta(hours=age) == now


def test_move_is_the_inverse_of_offset_across_the_date_line():
    end = move(15.0, 179.5, 300.0, 200.0)
    assert end[1] < 0
    assert offset(15.0, 179.5, *end) == pytest.approx((300.0, 200.0))


def test_cut_centres_on_the_storm_and_wraps_around_greenwich():
    lat, lon = np.meshgrid(np.arange(90, -91, -1), np.arange(360), indexing="ij")
    patch = cut(np.stack([lat, lon]).astype(np.float32), 20.2, -0.6)
    assert patch[0, HALF, HALF] == 20 and patch[1, HALF, HALF] == 359
    assert patch[0, HALF + 1, HALF] == 21 and patch[1, HALF, HALF + 1] == 0


def test_history_inputs_ignore_nothing_after_the_forecast_time_and_accept_missing_readings():
    f = history_features(track(wind=None))
    assert np.isnan(f["wind"]) and f["pres"] == 980.0
    assert f["vy6"] == pytest.approx(0.5 * 111.195 / 6)
    assert f["vx6"] < 0


def test_the_storm_is_followed_through_the_gfs_forecast():
    f = gfs_features(calm_patch((2, -1)), 15.0, 130.0, -9.0, 18.0)
    assert f["gfs_dy24"] == pytest.approx(4 * 111.2, abs=40)
    assert f["gfs_dx24"] == pytest.approx(-2 * 111.2 * np.cos(np.radians(15)), abs=40)


@needs_model
@pytest.mark.parametrize("source", ["MultiWeather", "GfsCorrected", "HistoryOnly"])
@pytest.mark.parametrize("lon", [130.0, -178.0])
def test_contributions_add_up_to_the_forecast(monkeypatch, source, lon):
    monkeypatch.setattr(inference_service, "storm_weather", lambda *a: None if source == "HistoryOnly" else calm_patch((1, -2)))
    monkeypatch.setattr(inference_service, "storm_pressure", lambda *a: ecmwf_patch() if source == "MultiWeather" else None)
    r = InferenceService(ModelLoader(MODELS, "3.1.0")).predict(PredictionRequest(observations=track(lon=lon)))
    parts = r.factor_contributions.values()
    assert sum(p.latitude_deg for p in parts) == pytest.approx(r.predicted_latitude, abs=1e-3)
    gap = sum(p.longitude_deg for p in parts) - r.predicted_longitude
    assert (gap + 180) % 360 - 180 == pytest.approx(0, abs=1e-3)
    assert sum(p.wind_kts for p in parts) == pytest.approx(r.predicted_wind_speed_kts, abs=0.06)
    assert r.forecast_ranges.weather_model_used is (source != "HistoryOnly")
    assert r.track_model_name == f"{source}TrackModel"
    assert r.forecast_ranges.track_km > 0


def test_no_gfs_data_means_none_and_not_an_error(monkeypatch):
    def refuse(*args):
        raise httpx.ConnectError("offline")

    monkeypatch.setattr(weather, "load_run", refuse)
    assert weather.storm_weather(START, 15.0, 130.0) is None
    assert weather.storm_weather(datetime(2005, 9, 1, tzinfo=UTC), 15.0, 130.0) is None
