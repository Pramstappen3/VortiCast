"""Sea-level pressure around a storm in ECMWF's open forecasts (AIFS and IFS, CC BY 4.0), to follow the storm."""

import json
from datetime import datetime, timedelta

import httpx
import numpy as np

ARCHIVE = "https://storage.googleapis.com/ecmwf-open-data"
CELL, HALF = 0.25, 48  # 12 degrees around the storm
AGE = {"aifs": 6, "ifs": 12}  # hours between the start of the newest published run and the forecast
LEADS = (0, 12, 24)


def run_for(model: str, when: datetime) -> datetime:
    """Counted from the last 6-hourly report time, because AIFS has 6-hourly steps."""
    floor = when.replace(hour=when.hour // 6 * 6, minute=0, second=0, microsecond=0)
    return floor - timedelta(hours=AGE[model])


def _paths(model: str, run: datetime, step: int) -> list[str]:
    start = f"{ARCHIVE}/{run:%Y%m%d}/{run:%H}z"
    name = f"{run:%Y%m%d%H}0000-{step}h"
    if model == "aifs":
        return [f"{start}/{folder}/0p25/oper/{name}-oper-fc" for folder in ("aifs-single", "aifs")]
    streams = ("oper", "scda") if run.hour % 12 == 0 else ("scda", "oper")
    return [f"{start}/{folder}/{s}/{name}-{s}-fc" for folder in ("ifs/0p25", "0p25", "0p4-beta") for s in streams]


def load_pressure(client: httpx.Client, model: str, run: datetime, step: int) -> np.ndarray | None:
    """Global field in hPa - 1000, latitude 90..-90 and longitude -180..179.75, or None when it was not published."""
    import eccodes

    for path in _paths(model, run, step):
        index = client.get(path + ".index")
        if index.status_code == 404:
            continue
        index.raise_for_status()
        rows = [json.loads(line) for line in index.text.splitlines() if '"msl"' in line]
        if not rows:
            continue
        first, length = rows[0]["_offset"], rows[0]["_length"]
        answer = client.get(path + ".grib2", headers={"Range": f"bytes={first}-{first + length - 1}"})
        answer.raise_for_status()
        if len(answer.content) != length:
            raise ValueError("The archive ignored the byte range")
        handle = eccodes.codes_new_from_message(answer.content)
        try:
            ni, nj = eccodes.codes_get(handle, "Ni"), eccodes.codes_get(handle, "Nj")
            west = eccodes.codes_get(handle, "longitudeOfFirstGridPointInDegrees")
            field = eccodes.codes_get_values(handle).reshape(nj, ni) / 100 - 1000
        finally:
            eccodes.codes_release(handle)
        field = np.roll(field, round(((west + 180) % 360) / 360 * ni), axis=1)
        if ni != 1440:  # 0.4 degrees before 2024: nearest cell
            field = field[np.round(np.linspace(0, nj - 1, 721)).astype(int)][:, np.arange(1440) * ni // 1440]
        return field.astype(np.float32)
    return None


def cut(field: np.ndarray, lat: float, lon: float) -> np.ndarray:
    """Rows from south to north around the nearest cell; empty beyond a pole."""
    row, col = round((90 - lat) / CELL), round((lon + 180) / CELL)
    out = np.full((2 * HALF + 1, 2 * HALF + 1), np.nan, np.float32)
    cols = np.arange(col - HALF, col + HALF + 1) % 1440
    for i, r in enumerate(range(row + HALF, row - HALF - 1, -1)):
        if 0 <= r <= 720:
            out[i] = field[r, cols]
    return out


def _low(p: np.ndarray, y: np.ndarray, x: np.ndarray, gy: float, gx: float, reach: float):
    """Centre (km) and depth of the low near (gy, gx)."""
    far = np.hypot(y - gy, x - gx)
    near = far < reach
    if not near.any() or np.isnan(p[near]).any():
        return None
    score = np.where(near, (p[near].mean() - p) / 4 - far / reach, -np.inf)
    i, j = np.unravel_index(np.argmax(score), score.shape)
    r = np.hypot(y - y[i, j], x - x[i, j])
    around = r < 150
    weight = np.where(around, np.maximum(np.nanmax(p[around]) - p, 0) ** 2, 0)
    if not weight.sum() > 0:
        return None
    ring = (r > 400) & (r < 700)
    depth = float(np.nanmean(p[ring]) - p[i, j]) if ring.any() else float("nan")
    return float((weight * y).sum() / weight.sum()), float((weight * x).sum() / weight.sum()), depth


def ecmwf_features(patch: np.ndarray, lat: float, lon: float, vx: float, vy: float) -> dict[str, float]:
    """`patch` is [AIFS and IFS, hours 0/12/24, south to north, west to east]. Movements are in km."""
    from app.ml.features_v3 import KM

    steps = np.arange(-HALF, HALF + 1) * CELL
    cos = np.cos(np.radians(lat))
    y = np.repeat(((round((90 - lat) / CELL) * -CELL + 90 - lat + steps) * KM)[:, None], len(steps), 1)
    x = np.repeat(((round((lon + 180) / CELL) * CELL - 180 - lon + steps) * KM * cos)[None], len(steps), 0)
    out: dict[str, float] = {}
    for m, model in enumerate(AGE):
        centre, found = (0.0, 0.0), []
        for k in range(3):
            guess = centre if k == 0 else (centre[0] + vy * 12, centre[1] + vx * 12)
            hit = _low(patch[m, k].astype(np.float32), y, x, *guess, 350.0 if k == 0 else 550.0)
            centre = hit[:2] if hit else guess
            found.append(hit)
        a = found[0]
        for k, ahead in ((1, 12), (2, 24)):
            b = found[k]
            out[f"{model}_dy{ahead}"] = float("nan") if a is None or b is None else b[0] - a[0]
            out[f"{model}_dx{ahead}"] = float("nan") if a is None or b is None else b[1] - a[1]
        out[f"{model}_off_y"], out[f"{model}_off_x"] = a[:2] if a else (float("nan"), float("nan"))
        for k, ahead in enumerate(LEADS):
            out[f"{model}_low{ahead}"] = found[k][2] if found[k] else float("nan")
        out[f"{model}_deepening"] = out[f"{model}_low24"] - out[f"{model}_low0"]
    return out
