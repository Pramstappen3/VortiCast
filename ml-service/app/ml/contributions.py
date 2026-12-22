"""Exact per-factor contributions for the linear (Ridge) forecast models.

A linear prediction is a sum of one term per feature, so each term is that feature's
exact contribution and no approximation such as SHAP sampling is needed. Contributions
describe how the model used its inputs. They do not show physical causes.

`prev_x` is always `curr_x - x_diff`, so the model can spread one effect arbitrarily
across those three features. The `prev_x` term is folded back into the current value and
the trend, which leaves the total unchanged but gives factors that can be interpreted.
"""

from typing import Any

import numpy as np

from app.ml.features import FEATURE_NAMES, feature_dict_to_array

BASELINE = "baseline"
CURRENT_WIND = "current_wind"
WIND_TREND = "wind_trend"
CURRENT_PRESSURE = "current_pressure"
PRESSURE_TREND = "pressure_trend"
POSITION = "position"
MOVEMENT = "movement"
SEASON = "season"

_FACTOR_BY_FEATURE = {
    "curr_lat": POSITION,
    "curr_lon": POSITION,
    "lat_diff": MOVEMENT,
    "lon_diff": MOVEMENT,
    "distance_traveled_km": MOVEMENT,
    "bearing_deg": MOVEMENT,
    "translation_speed_kmh": MOVEMENT,
    "curr_wind_speed_kts": CURRENT_WIND,
    "wind_speed_change_kts": WIND_TREND,
    "curr_pressure_mb": CURRENT_PRESSURE,
    "pressure_change_mb": PRESSURE_TREND,
    "day_of_year": SEASON,
    # Constant during training, so it only ever shifts the baseline.
    "forecast_horizon_hours": BASELINE,
}

# previous-value feature -> (current-value feature, change feature)
_PREVIOUS_VALUE_FEATURES = {
    "prev_lat": ("curr_lat", "lat_diff"),
    "prev_lon": ("curr_lon", "lon_diff"),
    "prev_wind_speed_kts": ("curr_wind_speed_kts", "wind_speed_change_kts"),
}


def _linear_contributions(ridge: Any, scaler: Any | None, features: dict[str, float]) -> dict[str, float]:
    """Splits `ridge.predict` into factors that sum to the prediction."""
    x = feature_dict_to_array(features)[0]
    mean = scaler.mean_ if scaler is not None else np.zeros(len(FEATURE_NAMES))
    scale = scaler.scale_ if scaler is not None else np.ones(len(FEATURE_NAMES))
    weights = dict(zip(FEATURE_NAMES, np.asarray(ridge.coef_, dtype=float) / scale, strict=True))
    centered = dict(zip(FEATURE_NAMES, x - mean, strict=True))

    out = dict.fromkeys([BASELINE, *_FACTOR_BY_FEATURE.values()], 0.0)
    out[BASELINE] = float(ridge.intercept_)
    for name, factor in _FACTOR_BY_FEATURE.items():
        out[factor] += weights[name] * centered[name]
    for name, (current, change) in _PREVIOUS_VALUE_FEATURES.items():
        trend_part = -weights[name] * centered[change]
        out[_FACTOR_BY_FEATURE[change]] += trend_part
        out[_FACTOR_BY_FEATURE[current]] += weights[name] * centered[name] - trend_part
    return out


def compute_factor_contributions(
    track_model: Any,
    intensity_model: Any,
    features: dict[str, float],
) -> dict[str, dict[str, float]]:
    """Returns each factor's contribution to predicted wind, latitude and longitude.

    Summing a column gives the model output before clamping (wind >= 0, latitude +/-90),
    longitude wrapping and rounding.
    """
    wind = _linear_contributions(intensity_model.model_wind, getattr(intensity_model, "scaler", None), features)
    track_scaler = getattr(track_model, "scaler", None)
    lat = _linear_contributions(track_model.model_lat, track_scaler, features)
    lon = _linear_contributions(track_model.model_lon, track_scaler, features)

    # The models predict changes from the current state, so the current state is itself a contribution.
    wind[CURRENT_WIND] += features["curr_wind_speed_kts"]
    lat[POSITION] += features["curr_lat"]
    lon[POSITION] += features["curr_lon"]

    return {
        factor: {
            "wind_kts": round(wind[factor], 4),
            "latitude_deg": round(lat[factor], 6),
            "longitude_deg": round(lon[factor], 6),
        }
        for factor in wind
    }
