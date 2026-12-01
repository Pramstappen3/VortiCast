"""Unit tests for v2.0.0 training split, isolation, and standalone artifact loading."""

import math
import subprocess
import sys
from datetime import UTC, datetime, timedelta
from pathlib import Path

import joblib
import numpy as np

ML_ROOT = Path(__file__).resolve().parents[1]
REPO_ROOT = ML_ROOT.parent
sys.path.insert(0, str(REPO_ROOT / "ml-service"))

from app.ml.baseline import VersionedIntensityModel, VersionedTrackModel  # noqa: E402
from src.training.train_v2 import split_train_val_storms  # noqa: E402


def test_deterministic_train_val_split_and_isolation():
    t0 = datetime(2023, 1, 1, 0, 0, tzinfo=UTC)
    storms = {
        f"S{i}": [{"timestamp_utc": t0 + timedelta(days=i), "latitude": 10.0, "longitude": -80.0}]
        for i in range(10)
    }
    earlier = [f"S{i}" for i in range(10)]
    tr1, val1 = split_train_val_storms(storms, earlier, val_fraction=0.2)
    tr2, val2 = split_train_val_storms(storms, earlier, val_fraction=0.2)

    assert tr1 == tr2 and val1 == val2
    assert set(tr1).isdisjoint(set(val1))
    assert len(tr1) == 8 and len(val1) == 2


def test_v2_models_fit_serialize_and_predict_interface(tmp_path: Path):
    X = np.random.default_rng(42).normal(size=(12, 16))
    y_dlat = np.zeros(12)
    y_dlon = np.zeros(12)
    y_dw = np.zeros(12)

    tm = VersionedTrackModel(alpha=1.0).fit(X, y_dlat, y_dlon)
    im = VersionedIntensityModel(alpha=1.0).fit(X, y_dw)

    tp = tmp_path / "t.joblib"
    ip = tmp_path / "i.joblib"
    joblib.dump(tm, tp)
    joblib.dump(im, ip)

    tm_loaded = joblib.load(tp)
    im_loaded = joblib.load(ip)

    feat = {
        "curr_lat": 15.0, "curr_lon": -90.0, "prev_lat": 14.5, "prev_lon": -89.5,
        "lat_diff": 0.5, "lon_diff": -0.5, "distance_traveled_km": 75.0, "bearing_deg": 315.0,
        "translation_speed_kmh": 12.5, "curr_wind_speed_kts": 60.0, "prev_wind_speed_kts": 55.0,
        "wind_speed_change_kts": 5.0, "curr_pressure_mb": 990.0, "pressure_change_mb": -5.0,
        "day_of_year": 250.0, "forecast_horizon_hours": 24.0,
    }
    lat, lon = tm_loaded.predict(feat)
    wind = im_loaded.predict(feat)
    assert -90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0
    assert wind >= 0.0 and math.isfinite(wind)


def test_v2_artifacts_load_in_fresh_subprocess_and_predict():
    code = f"""
import math, sys
from pathlib import Path
import joblib
sys.path.insert(0, {str(REPO_ROOT / "ml-service")!r})
t = joblib.load({str(ML_ROOT / "saved_models" / "baseline_track_model_v2.joblib")!r})
i = joblib.load({str(ML_ROOT / "saved_models" / "baseline_intensity_model_v2.joblib")!r})
assert type(t).__module__ == 'app.ml.baseline', type(t).__module__
assert type(i).__module__ == 'app.ml.baseline', type(i).__module__
assert t.alpha == 0.01 and t.is_fitted and hasattr(t.scaler, 'mean_')
assert i.alpha == 500.0 and i.is_fitted and hasattr(i.scaler, 'mean_')
feat = {{
    'curr_lat': 15.0, 'curr_lon': -90.0, 'prev_lat': 14.5, 'prev_lon': -89.5,
    'lat_diff': 0.5, 'lon_diff': -0.5, 'distance_traveled_km': 75.0, 'bearing_deg': 315.0,
    'translation_speed_kmh': 12.5, 'curr_wind_speed_kts': 60.0, 'prev_wind_speed_kts': 55.0,
    'wind_speed_change_kts': 5.0, 'curr_pressure_mb': 990.0, 'pressure_change_mb': -5.0,
    'day_of_year': 250.0, 'forecast_horizon_hours': 24.0,
}}
lat, lon = t.predict(feat)
wind = i.predict(feat)
assert math.isfinite(lat) and math.isfinite(lon) and math.isfinite(wind)
print('FRESH_OK', lat, lon, wind)
"""
    res = subprocess.run([sys.executable, "-c", code], capture_output=True, text=True, check=True)
    assert "FRESH_OK" in res.stdout
