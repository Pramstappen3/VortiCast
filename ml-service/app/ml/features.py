"""Feature extraction and engineering for tropical cyclone forecasting."""

import math
from datetime import UTC, datetime
from typing import Any

import numpy as np

FEATURE_NAMES = [
    "curr_lat",
    "curr_lon",
    "prev_lat",
    "prev_lon",
    "lat_diff",
    "lon_diff",
    "distance_traveled_km",
    "bearing_deg",
    "translation_speed_kmh",
    "curr_wind_speed_kts",
    "prev_wind_speed_kts",
    "wind_speed_change_kts",
    "curr_pressure_mb",
    "pressure_change_mb",
    "day_of_year",
    "forecast_horizon_hours",
]


def parse_to_utc(dt: datetime | str) -> datetime:
    if isinstance(dt, str):
        dt = datetime.fromisoformat(dt.replace("Z", "+00:00"))
    if dt.tzinfo is None:
        return dt.replace(tzinfo=UTC)
    return dt.astimezone(UTC)


def hours_between(t1: datetime, t2: datetime) -> float:
    return (t2 - t1).total_seconds() / 3600.0


def haversine_distance_km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    r = 6371.0
    phi1, phi2 = math.radians(lat1), math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dlambda = math.radians(lon2 - lon1)
    a = math.sin(dphi / 2) ** 2 + math.cos(phi1) * math.cos(phi2) * math.sin(dlambda / 2) ** 2
    return round(2 * r * math.atan2(math.sqrt(a), math.sqrt(1 - a)), 4)


def calculate_bearing(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    phi1, phi2 = math.radians(lat1), math.radians(lat2)
    dlambda = math.radians(lon2 - lon1)
    y = math.sin(dlambda) * math.cos(phi2)
    x = math.cos(phi1) * math.sin(phi2) - math.sin(phi1) * math.cos(phi2) * math.cos(dlambda)
    return round((math.degrees(math.atan2(y, x)) + 360.0) % 360.0, 2)


def calculate_speed_kmh(distance_km: float, dt_hours: float) -> float | None:
    if dt_hours <= 0:
        return None
    return round(distance_km / dt_hours, 2)


def find_imputed_inputs(observations: list[dict[str, Any]]) -> list[str]:
    """Lists wind and pressure factors that rest on default values in the last two observations."""
    prev, curr = sorted(observations, key=lambda x: parse_to_utc(x["timestamp_utc"]))[-2:]
    imputed = []
    for column, current_factor, trend_factor in (
        ("wind_speed_kts", "current_wind", "wind_trend"),
        ("central_pressure_mb", "current_pressure", "pressure_trend"),
    ):
        if curr.get(column) is None:
            imputed.append(current_factor)
        if curr.get(column) is None or prev.get(column) is None:
            imputed.append(trend_factor)
    return imputed


def extract_features_from_sequence(
    observations: list[dict[str, Any]],
    forecast_horizon_hours: int = 24,
) -> dict[str, float]:
    """Extracts model features from a chronological sequence of observations.

    Requires at least 2 chronological observations.
    """
    if len(observations) < 2:
        raise ValueError("At least 2 chronological observations are required to compute motion dynamics.")

    sorted_obs = sorted(observations, key=lambda x: parse_to_utc(x["timestamp_utc"]))
    curr = sorted_obs[-1]
    prev = sorted_obs[-2]

    curr_time = parse_to_utc(curr["timestamp_utc"])
    prev_time = parse_to_utc(prev["timestamp_utc"])
    dt_hours = max(0.1, hours_between(prev_time, curr_time))

    curr_lat = float(curr["latitude"])
    curr_lon = float(curr["longitude"])
    prev_lat = float(prev["latitude"])
    prev_lon = float(prev["longitude"])

    lat_diff = curr_lat - prev_lat
    lon_diff = curr_lon - prev_lon
    if lon_diff > 180.0:
        lon_diff -= 360.0
    elif lon_diff < -180.0:
        lon_diff += 360.0

    dist_km = haversine_distance_km(prev_lat, prev_lon, curr_lat, curr_lon)
    bearing = calculate_bearing(prev_lat, prev_lon, curr_lat, curr_lon)
    speed = calculate_speed_kmh(dist_km, dt_hours) or 0.0

    curr_wind = float(curr["wind_speed_kts"]) if curr.get("wind_speed_kts") is not None else 35.0
    prev_wind = float(prev["wind_speed_kts"]) if prev.get("wind_speed_kts") is not None else curr_wind
    wind_diff = curr_wind - prev_wind

    curr_pres = float(curr["central_pressure_mb"]) if curr.get("central_pressure_mb") is not None else 1005.0
    prev_pres = float(prev["central_pressure_mb"]) if prev.get("central_pressure_mb") is not None else curr_pres
    pres_diff = curr_pres - prev_pres

    day_of_year = float(curr_time.timetuple().tm_yday)

    return {
        "curr_lat": curr_lat,
        "curr_lon": curr_lon,
        "prev_lat": prev_lat,
        "prev_lon": prev_lon,
        "lat_diff": round(lat_diff, 4),
        "lon_diff": round(lon_diff, 4),
        "distance_traveled_km": dist_km,
        "bearing_deg": bearing,
        "translation_speed_kmh": speed,
        "curr_wind_speed_kts": curr_wind,
        "prev_wind_speed_kts": prev_wind,
        "wind_speed_change_kts": round(wind_diff, 2),
        "curr_pressure_mb": curr_pres,
        "pressure_change_mb": round(pres_diff, 2),
        "day_of_year": day_of_year,
        "forecast_horizon_hours": float(forecast_horizon_hours),
    }


def feature_dict_to_array(feature_dict: dict[str, float]) -> np.ndarray:
    """Converts feature dictionary to a 2D numpy array ordered by FEATURE_NAMES."""
    return np.array([[feature_dict[name] for name in FEATURE_NAMES]], dtype=float)

