"""Reads the surroundings of a storm from NOAA's GFS weather model (free archive on AWS, from March 2021)."""

import math
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta

import httpx
import numpy as np

ARCHIVE = "https://noaa-gfs-bdp-pds.s3.amazonaws.com"
HALF = 20  # degrees around the storm, at 1 degree per cell
WIND = [f"{c}GRD:{level} mb" for level in (850, 500, 200) for c in "UV"]
FIELDS = ["PRMSL:mean sea level", *WIND, "RH:700 mb", "TMP:surface"]
LEADS = (0, 12, 24)  # hours after the forecast is made


def run_for(when: datetime) -> tuple[datetime, int]:
    """The newest run that was already published at `when`, and its age in hours."""
    floor = when.replace(hour=when.hour // 6 * 6, minute=0, second=0, microsecond=0)
    run = floor - timedelta(hours=6)
    return run, round((when - run).total_seconds() / 3600)


def _ranges(index: str) -> dict[str, tuple[int, int]]:
    rows = [line.split(":") for line in index.splitlines() if line]
    starts = [int(r[1]) for r in rows]
    found = {}
    for i, r in enumerate(rows[:-1]):
        name = f"{r[3]}:{r[4]}"
        if name in FIELDS and name not in found:
            found[name] = (starts[i], starts[i + 1] - 1)
    return found


def _decode(message: bytes) -> np.ndarray:
    import eccodes

    handle = eccodes.codes_new_from_message(message)
    try:
        return eccodes.codes_get_values(handle).reshape(181, 360).astype(np.float32)
    finally:
        eccodes.codes_release(handle)


def load_run(client: httpx.Client, run: datetime, step: int, pool: ThreadPoolExecutor | None = None) -> np.ndarray:
    """All FIELDS of one forecast step, as [field, latitude 90..-90, longitude 0..359]."""
    url = f"{ARCHIVE}/gfs.{run:%Y%m%d}/{run:%H}/atmos/gfs.t{run:%H}z.pgrb2.1p00.f{step:03d}"
    index = client.get(url + ".idx")
    index.raise_for_status()
    ranges = _ranges(index.text)
    missing = [f for f in FIELDS if f not in ranges]
    if missing:
        raise ValueError(f"GFS run {run:%Y-%m-%d %HZ} +{step}h has no {missing[0]}")
    # U and V of one level are neighbours in the file, so they are read together.
    groups: list[list[str]] = []
    for name in sorted(FIELDS, key=lambda f: ranges[f][0]):
        if groups and ranges[groups[-1][-1]][1] + 1 == ranges[name][0]:
            groups[-1].append(name)
        else:
            groups.append([name])

    def read(group: list[str]) -> list[tuple[str, np.ndarray]]:
        first = ranges[group[0]][0]
        answer = client.get(url, headers={"Range": f"bytes={first}-{ranges[group[-1]][1]}"})
        answer.raise_for_status()
        if answer.status_code != 206:
            raise ValueError("The archive ignored the byte range")
        return [(n, _decode(answer.content[ranges[n][0] - first : ranges[n][1] + 1 - first])) for n in group]

    out = np.empty((len(FIELDS), 181, 360), np.float32)
    for part in (pool.map if pool else map)(read, groups):
        for name, values in part:
            out[FIELDS.index(name)] = values
    return out


def cut(fields: np.ndarray, lat: float, lon: float) -> np.ndarray:
    """The square around the nearest whole degree. Rows run from south to north. Beyond a pole it is empty."""
    row, col = 90 - round_half(lat), round_half(lon) % 360
    out = np.full((fields.shape[0], 2 * HALF + 1, 2 * HALF + 1), np.nan, np.float32)
    cols = np.arange(col - HALF, col + HALF + 1) % 360
    for i, r in enumerate(range(row + HALF, row - HALF - 1, -1)):
        if 0 <= r <= 180:
            out[:, i] = fields[:, r, cols]
    return out


def round_half(x: float) -> int:
    return math.floor(x + 0.5)
