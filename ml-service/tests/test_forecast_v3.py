"""Tests for the v3 forecast: inputs, GFS timing, fallback, and explanations that add up."""

from datetime import UTC, datetime, timedelta
from pathlib import Path

import httpx
import numpy as np
import pytest

from app.ml import ecmwf, hurricane_models
from app.ml.features_v3 import gfs_features, history_features, move, offset
from app.ml.gfs import FIELDS, HALF, cut, run_for
from app.schemas.prediction_request import PredictionRequest
from app.services import inference_service, weather
from app.services.inference_service import InferenceService
from app.services.model_loader import ModelLoader

MODELS = Path(__file__).resolve().parents[2] / "ml" / "saved_models"
needs_model = pytest.mark.skipif(not (MODELS / "forecast_v3_1.joblib").is_file(), reason="model file is not in Git")
needs_label = pytest.mark.skipif(not (MODELS / "forecast_v3_2.joblib").is_file(), reason="model file is not in Git")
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


DECK = """AL, 05, 2025090206, 03, DSHP,  24, 190N, 1230E, 75, 0, XX
AL, 05, 2025090300, 03, DSHP,  24, 190N, 1230E, 75, 0, XX,  34, NEQ
AL, 05, 2025090300, 03, DSHP,  24, 190N, 1230E, 75, 0, XX,  50, NEQ
AL, 05, 2025090300, 03, LGEM,  24, 190N, 1230E, 40, 0, XX
AL, 05, 2025090300, 03, HWFI,  24, 190N, 1230E, 62, 0, XX
AL, 05, 2025090300, 03, OFCL,  24, 190N, 1230E, 99, 0, XX
AL, 05, 2025090300, 03, CHIP,  24, 190N, 1230E, 0, 0, XX""".splitlines()


def test_only_hurricane_models_that_exist_at_forecast_time_are_read():
    winds = hurricane_models.aid_winds(DECK, datetime(2025, 9, 3, tzinfo=UTC))
    assert winds == {("DSHP", 24): 75.0, ("LGEM", 24): 40.0, ("HWFI", 24): 62.0}
    f = hurricane_models.aid_features(winds, 60.0)
    assert set(f) == set(hurricane_models.INPUTS)
    assert f["aid_DSHP_24"] == 15 and f["aid_n24"] == 3 and f["aid_mean24"] == pytest.approx(-1) and np.isnan(f["aid_CHIP_24"])


def test_a_storm_is_found_by_its_position():
    line = "SH, 05, 2025010106,   , BEST,   0, 150S, 1795W,  45, 995, TS"
    when = datetime(2025, 1, 1, 6, tzinfo=UTC)
    assert hurricane_models.passes_by(line, when, -15.2, 179.9)  # across the date line
    assert not hurricane_models.passes_by(line, when, -17.0, -179.5)
    assert not hurricane_models.passes_by(line, when + timedelta(hours=6), -15.0, -179.5)
    assert hurricane_models.season_files(datetime(2026, 12, 25, tzinfo=UTC), -12, 90) == (["sh"], 2027)


def test_reasons_come_from_the_numbers_of_the_forecast():
    winds = {("DSHP", 24): 75.0, ("LGEM", 24): 40.0, ("HWFI", 24): 62.0}
    near = hurricane_models.reasons([0.1, 0.42, 0.48], 8.0, winds, 60.0)
    assert "+8 kt is close to the 10 kt limit between Hold and Strengthen" in near[0]
    assert "between -20 kt and +15 kt" in near[1] and "48% for Strengthen against 42% for Hold" in near[2]
    assert hurricane_models.reasons([0.05, 0.65, 0.3], 1.0, {("CHIP", 24): 60.0}, 60.0)  # never empty


@needs_label
@pytest.mark.parametrize("winds", [None, {("CHIP", 24): 95.0, ("CHP5", 24): 100.0}])
def test_the_label_leaves_the_forecast_unchanged_and_explains_doubt(monkeypatch, winds):
    monkeypatch.setattr(inference_service, "storm_weather", lambda *a: calm_patch((1, -2)))
    monkeypatch.setattr(inference_service, "storm_pressure", lambda *a: ecmwf_patch())
    monkeypatch.setattr(inference_service, "storm_aids", lambda *a: winds)
    request = PredictionRequest(observations=track())
    old, new = (InferenceService(ModelLoader(MODELS, v)).predict(request) for v in ("3.1.0", "3.2.0"))
    assert old.intensity_label is None
    assert (new.predicted_wind_speed_kts, new.predicted_latitude, new.forecast_ranges) == (
        old.predicted_wind_speed_kts, old.predicted_latitude, old.forecast_ranges)
    label = new.intensity_label
    assert sum(label.chances.values()) == pytest.approx(1, abs=0.01)
    assert max(label.chances, key=label.chances.get) == label.name
    assert label.sure is (not label.reasons)


def test_an_unreachable_archive_is_not_an_error(monkeypatch):
    def refuse(*args):
        raise httpx.ConnectError("offline")

    monkeypatch.setattr(weather, "_first", refuse)
    assert weather.storm_aids(START, 15.0, 130.0) is None
    assert weather.storm_aids(datetime(2005, 9, 1, tzinfo=UTC), 15.0, 130.0) == {}


def test_adt_is_found_by_the_storm_number_and_checked_by_its_place(monkeypatch):
    track = "\n".join(f"SH, 05, 202612030{h},   , BEST,   0, 127S,  709E,  45, 995, TS" for h in (0, 6))
    line = "2026DEC03 0{}1500  2.0 1006.0  30.0  2.0 2.0 2.0  NO LIMIT  OFF  OFF  -24.56 -42.63  CRVBND   N/A   N/A    {}  {}  FCST    MET7 21.9"
    pages = {"archive2026/05S-list.txt": "\n".join(line.format(h, "-12.67", "-70.94") for h in range(5)),
             "05P-list.txt": "\n".join(line.format(h, "-12.67", "-170.94") for h in range(5))}

    def page(self, url):
        text = pages.get(url.removeprefix(weather.ADT_URL))
        return httpx.Response(200 if text else 404, text=text or "", request=httpx.Request("GET", url))

    monkeypatch.setattr(weather, "_season_tracks", lambda *a: {"sh052027": track})
    monkeypatch.setattr(httpx.Client, "get", page)
    when = datetime(2026, 12, 3, 5, tzinfo=UTC)
    assert weather.storm_adt(when, -12.7, 70.9)[0, 2] == 70.94
    assert weather.storm_adt(when, -12.7, 90.0) is None
    assert weather.storm_adt(when + timedelta(days=3), -12.7, 70.9) is None

    def refuse(self, url):
        raise httpx.ConnectError("offline")

    monkeypatch.setattr(httpx.Client, "get", refuse)
    assert weather.storm_adt(when, -12.7, 70.9) is None
