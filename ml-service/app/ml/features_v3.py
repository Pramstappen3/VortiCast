"""Inputs of the v3 forecast models: the storm's last 24 hours, and the weather around it from GFS.

Every value only uses observations up to the time of the forecast. Distances are in km towards the east (x) and
the north (y). A value that is not known is NaN, which the models accept.
"""

import math
from datetime import datetime
from functools import lru_cache
from pathlib import Path
from typing import Any

import numpy as np

from app.ml.features import parse_to_utc
from app.ml.gfs import FIELDS, HALF, round_half

KM = 111.195
NAN = float("nan")
MAPS = Path(__file__).parent / "data" / "maps.npz"
BACK = (3, 6, 12, 18, 24)
MAX_READING_AGE = 24.0


@lru_cache
def _maps() -> tuple[np.ndarray, np.ndarray]:
    with np.load(MAPS) as z:
        return z["coast_km"].astype(np.float32), z["sst_c"].astype(np.float32)


def coast_km(lat: float, lon: float) -> float:
    """Distance to the coast, negative over land."""
    grid = _maps()[0]
    return float(grid[min(359, max(0, int((lat + 90) * 2))), int((lon % 360) * 2) % 720])


def usual_sst(lat: float, lon: float, when: datetime) -> float:
    grid = _maps()[1]
    i, j = min(179, max(0, int(lat + 90))), int(lon % 360) % 360
    month = when.month - 1 + (when.day - 15) / 30.5
    a = math.floor(month)
    part = month - a
    return float((1 - part) * grid[a % 12, i, j] + part * grid[(a + 1) % 12, i, j])


def wrap(lon: float) -> float:
    return (lon + 180) % 360 - 180


def move(lat: float, lon: float, x: float, y: float) -> tuple[float, float]:
    """The place x km east and y km north. The inverse of `offset`."""
    return max(-90.0, min(90.0, lat + y / KM)), wrap(lon + x / (KM * max(0.1, math.cos(math.radians(lat)))))


def offset(lat: float, lon: float, lat2: float, lon2: float) -> tuple[float, float]:
    return wrap(lon2 - lon) * KM * max(0.1, math.cos(math.radians(lat))), (lat2 - lat) * KM


def _at(hours: np.ndarray, values: np.ndarray, when: float, reach: float) -> float:
    """Value at `when` (hours, <= 0) between known readings that are at most `reach` hours apart."""
    ok = ~np.isnan(values)
    h, v = hours[ok], values[ok]
    if len(h) == 0:
        return NAN
    j = int(np.searchsorted(h, when))
    if j < len(h) and h[j] == when:
        return float(v[j])
    if j == 0 or j == len(h) or h[j] - h[j - 1] > reach:
        return NAN
    return float(np.interp(when, h[j - 1 : j + 1], v[j - 1 : j + 1]))


def history_features(observations: list[dict[str, Any]]) -> dict[str, float]:
    """`observations` are sorted by time and end at the moment of the forecast. At least two are needed."""
    if len(observations) < 2:
        raise ValueError("At least 2 observations are required.")
    now = parse_to_utc(observations[-1]["timestamp_utc"])
    age = (now - parse_to_utc(observations[0]["timestamp_utc"])).total_seconds() / 3600
    recent = observations[-20:]
    hours = np.array([(parse_to_utc(o["timestamp_utc"]) - now).total_seconds() / 3600 for o in recent])
    lat, lon = float(recent[-1]["latitude"]), float(recent[-1]["longitude"])
    xy = np.array([offset(lat, lon, o["latitude"], o["longitude"]) for o in recent])
    side = 1.0 if lat >= 0 else -1.0

    def series(name: str) -> np.ndarray:
        return np.array([NAN if o.get(name) is None else float(o[name]) for o in recent])

    out = {
        "lat": lat,
        "abs_lat": abs(lat),
        "lon_sin": math.sin(math.radians(lon)),
        "lon_cos": math.cos(math.radians(lon)),
        "lon": lon % 360,
        "age_h": min(age, 480.0),
        "hour": float(now.hour % 6),
    }
    season = 2 * math.pi * (now.timetuple().tm_yday / 365.25 + (0 if side > 0 else 0.5))
    out["season_sin"], out["season_cos"] = math.sin(season), math.cos(season)

    for back in BACK:
        x, y = _at(hours, xy[:, 0], -back, 12), _at(hours, xy[:, 1], -back, 12)
        out[f"vx{back}"], out[f"vy{back}"] = -x / back, -y / back
    # Speed now: over 6 hours, or over the last step of a new storm
    step = max(1.0, -hours[-2])
    vx = -xy[-2, 0] / step if math.isnan(out["vx6"]) else out["vx6"]
    vy = -xy[-2, 1] / step if math.isnan(out["vy6"]) else out["vy6"]
    out["vx"], out["vy"], out["speed"] = vx, vy, math.hypot(vx, vy)
    out["poleward"] = vy * side
    out["ax"], out["ay"] = vx - out["vx18"], vy - out["vy18"]

    for name, key in (("wind_speed_kts", "wind"), ("central_pressure_mb", "pres")):
        values = series(name)
        known = np.flatnonzero(~np.isnan(values))
        last = int(known[-1]) if len(known) and -hours[known[-1]] <= MAX_READING_AGE else None
        out[key] = NAN if last is None else float(values[last])
        out[f"{key}_age"] = NAN if last is None else float(-hours[last])
        for back in (6, 12, 24):
            before = NAN if last is None else _at(hours, values, hours[last] - back, 12)
            out[f"{key}_d{back}"] = out[key] - before
    winds = [float(o["wind_speed_kts"]) for o in observations if o.get("wind_speed_kts") is not None]
    out["wind_max"] = max(winds) if winds else NAN

    for ahead in (0, 6, 12, 24):
        a, b = move(lat, lon, vx * ahead, vy * ahead)
        out[f"coast{ahead}"] = max(-1500.0, min(1500.0, coast_km(a, b)))
        out[f"sst{ahead}"] = usual_sst(a, b, now)
    return out


_I = {name: i for i, name in enumerate(FIELDS)}
_OFFSETS = np.arange(-HALF, HALF + 1, dtype=np.float32)


def _find_storm(p: np.ndarray, vort: np.ndarray, y: np.ndarray, x: np.ndarray, gy: float, gx: float, reach: float):
    """Centre of the low near (gy, gx), all in km from the middle of the square."""
    far = np.hypot(y - gy, x - gx)
    near = far < reach
    if not near.any() or np.isnan(p[near]).any():
        return None
    background = p[near].mean()
    spin = np.maximum(vort, 0)
    score = np.where(near, (background - p) / 4 + spin / 8 - far / reach, -np.inf)
    i, j = np.unravel_index(np.argmax(score), score.shape)
    around = np.hypot(y - y[i, j], x - x[i, j]) < 260
    weight = np.where(around, np.maximum(p[around].max() - p, 0) ** 2, 0)
    if weight.sum() <= 0:
        return None
    return float((weight * y).sum() / weight.sum()), float((weight * x).sum() / weight.sum()), i, j


def gfs_features(patch: np.ndarray, lat: float, lon: float, vx: float, vy: float) -> dict[str, float]:
    """`patch` is [hours 0/12/24, field, south to north, west to east] around the storm, pressure in hPa - 1000."""
    side = 1.0 if lat >= 0 else -1.0
    lats = round_half(lat) + _OFFSETS
    y = np.repeat(((lats - lat) * KM)[:, None], len(_OFFSETS), 1)
    x0 = (round_half(lon) + _OFFSETS - lon) * KM * math.cos(math.radians(lat))
    x = np.repeat(x0[None], len(_OFFSETS), 0)
    # True east-west distance of a cell, for circles far from the first latitude
    narrow = np.maximum(0.1, np.cos(np.radians(np.clip(lats, -89, 89))))[:, None] / math.cos(math.radians(lat))
    out: dict[str, float] = {}
    centre = (0.0, 0.0)
    found: list[tuple[float, float] | None] = []
    for k, ahead in enumerate((0, 12, 24)):
        f = patch[k].astype(np.float32)
        u, v = f[_I["UGRD:850 mb"]], f[_I["VGRD:850 mb"]]
        vort = side * (np.gradient(v, axis=1) / (narrow * math.cos(math.radians(lat))) - np.gradient(u, axis=0)) * 1e5 / (KM * 1000)
        if k == 0:
            guess, reach = (0.0, 0.0), 350.0
        else:
            guess, reach = (centre[0] + vy * 12, centre[1] + vx * 12), 550.0
        hit = _find_storm(f[_I["PRMSL:mean sea level"]], vort, y, x, *guess, reach)
        centre = (hit[0], hit[1]) if hit else guess
        found.append(centre if hit else None)
        cy, cx = centre
        r = np.hypot(y - cy, (x - cx) * narrow)
        inner, ring, wide = r < 300, (r > 300) & (r < 800), r < 800
        tag = f"_{ahead}"
        for level in (850, 500, 200):
            for c in "UV":
                field = f[_I[f"{c}GRD:{level} mb"]]
                out[f"{c.lower()}{level}{tag}"] = float(field[ring].mean()) if ring.any() else NAN
        for c in "uv":  # flow through the depth of the storm, km per hour
            out[f"{c}_steer{tag}"] = 3.6 * (0.45 * out[f"{c}850{tag}"] + 0.4 * out[f"{c}500{tag}"] + 0.15 * out[f"{c}200{tag}"])
        out[f"shear{tag}"] = math.hypot(out[f"u200{tag}"] - out[f"u850{tag}"], out[f"v200{tag}"] - out[f"v850{tag}"])
        speed = np.hypot(u, v)
        out[f"gfs_wind{tag}"] = float(speed[inner].max()) if inner.any() else NAN
        out[f"gfs_low{tag}"] = float(f[0][inner].min() - f[0][ring].mean()) if inner.any() and ring.any() else NAN
        out[f"gfs_spin{tag}"] = float(vort[inner].max()) if inner.any() else NAN
        out[f"rh{tag}"] = float(f[_I["RH:700 mb"]][wide].mean()) if wide.any() else NAN
        out[f"rh_in{tag}"] = float(f[_I["RH:700 mb"]][inner].mean()) if inner.any() else NAN
        t200 = f[_I["TMP:surface"]] - 273.15
        out[f"surface_t{tag}"] = float(t200[inner].mean()) if inner.any() else NAN
        here = move(lat, lon, cx, cy)
        out[f"gfs_coast{tag}"] = max(-1500.0, min(1500.0, coast_km(*here)))
    for k, ahead in ((1, 12), (2, 24)):
        a, b = found[0], found[k]
        out[f"gfs_dy{ahead}"] = NAN if a is None or b is None else b[0] - a[0]
        out[f"gfs_dx{ahead}"] = NAN if a is None or b is None else b[1] - a[1]
    out["gfs_off_y"], out["gfs_off_x"] = found[0] if found[0] else (NAN, NAN)
    for name in ("gfs_wind", "gfs_low", "gfs_spin", "shear"):
        out[f"{name}_change"] = out[f"{name}_24"] - out[f"{name}_0"]
    out["steer_dx"] = 6 * out["u_steer_0"] + 12 * out["u_steer_12"] + 6 * out["u_steer_24"]
    out["steer_dy"] = 6 * out["v_steer_0"] + 12 * out["v_steer_12"] + 6 * out["v_steer_24"]
    return out
