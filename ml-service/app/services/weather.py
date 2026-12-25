"""Forecasts for a storm: GFS from NOAA's archive, AIFS and IFS from ECMWF's, hurricane models from NCAR's, and ADT estimates."""

import logging
import re
import threading
import time
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from datetime import UTC, datetime
from typing import Any

import httpx
import numpy as np

from app.ml import ecmwf, hurricane_models
from app.ml.gfs import LEADS, cut, load_run, run_for
from app.ml.storm_series import read_adt

logger = logging.getLogger("vorticast.ml.weather")

FIRST = datetime(2021, 3, 24, tzinfo=UTC)  # older runs have another layout and another GFS version
ECMWF_FIRST = datetime(2024, 1, 16, tzinfo=UTC)
TIMEOUT = httpx.Timeout(8, connect=4)
KEEP = 64
ATCF = "https://hurricanes.ral.ucar.edu/repository/data"
ATCF_FIRST = datetime(2021, 1, 1, tzinfo=UTC)
TRACKS_FRESH = 1800  # seconds before the list of storm tracks is read again

_cache: OrderedDict[tuple, Any] = OrderedDict()
_tracks: dict[tuple[str, int], tuple[float, dict[str, str]]] = {}
_lock = threading.Lock()


def storm_weather(when: datetime, lat: float, lon: float) -> np.ndarray | None:
    """[hours 0/12/24, field, south to north, west to east], or None when GFS cannot be read."""
    if when < FIRST:
        return None
    key = ("gfs", when, round(lat, 2), round(lon, 2))
    if (known := _cached(key)) is not None:
        return known
    run, age = run_for(when)
    try:
        with httpx.Client(timeout=TIMEOUT) as client, ThreadPoolExecutor(3) as steps, ThreadPoolExecutor(12) as reads:
            parts = steps.map(lambda lead: cut(load_run(client, run, age + lead, reads), lat, lon), LEADS)
            patch = np.stack(list(parts))
    except (httpx.HTTPError, ValueError, RuntimeError) as error:
        logger.warning("No GFS data for %s: %s", f"{when:%Y-%m-%d %H:%MZ}", type(error).__name__)
        return None
    patch[:, 0] = patch[:, 0] / 100 - 1000  # hPa above 1000, as in training
    return _keep(key, patch.astype(np.float16))


def storm_pressure(when: datetime, lat: float, lon: float) -> np.ndarray | None:
    """[AIFS and IFS, hours 0/12/24, south to north, west to east] in hPa - 1000. Empty where a model has nothing."""
    if when < ECMWF_FIRST or when.hour % 3 or when.minute:
        return None
    key = ("ecmwf", when, round(lat, 2), round(lon, 2))
    if (known := _cached(key)) is not None:
        return known
    size = 2 * ecmwf.HALF + 1
    patch = np.full((len(ecmwf.AGE), len(ecmwf.LEADS), size, size), np.nan, np.float32)

    def read(job: tuple[int, str, int, int]) -> None:
        m, model, k, lead = job
        field = ecmwf.load_pressure(client, model, ecmwf.run_for(model, when), ecmwf.AGE[model] + lead)
        if field is not None:
            patch[m, k] = ecmwf.cut(field, lat, lon)

    jobs = [(m, model, k, lead) for m, model in enumerate(ecmwf.AGE) for k, lead in enumerate(ecmwf.LEADS)]
    try:
        with httpx.Client(timeout=TIMEOUT) as client, ThreadPoolExecutor(len(jobs)) as pool:
            list(pool.map(read, jobs))
    except (httpx.HTTPError, ValueError, RuntimeError) as error:
        logger.warning("No ECMWF data for %s: %s", f"{when:%Y-%m-%d %H:%MZ}", type(error).__name__)
        return None
    return _keep(key, patch.astype(np.float16))


def storm_aids(when: datetime, lat: float, lon: float) -> dict[tuple[str, int], float] | None:
    """Winds of the hurricane models by name and hours ahead. Empty when they have none, None when the archive fails."""
    if when < ATCF_FIRST or when.hour % 6 or when.minute:
        return {}
    key = ("aids", when, round(lat, 2), round(lon, 2))
    if (known := _cached(key)) is not None:
        return known
    basins, year = hurricane_models.season_files(when, lat, lon)
    try:
        with httpx.Client(timeout=TIMEOUT) as client, ThreadPoolExecutor(8) as pool:
            for basin in basins:
                for storm, track in _season_tracks(client, pool, basin, year).items():
                    if hurricane_models.passes_by(track, when, lat, lon):
                        answer = _first(client, "adecks_open", year, f"a{storm}.dat")
                        lines = answer.text.splitlines() if answer is not None else []
                        return _keep(key, hurricane_models.aid_winds(lines, when))
    except (httpx.HTTPError, ValueError) as error:
        logger.warning("No hurricane models for %s: %s", f"{when:%Y-%m-%d %H:%MZ}", type(error).__name__)
        return None
    return {}


def _first(client: httpx.Client, folder: str, year: int, name: str) -> httpx.Response | None:
    """Past seasons have a folder of their own, and the current one can also be in the main folder."""
    for place in (f"{ATCF}/{folder}/{year}/{name}", f"{ATCF}/{folder}/{name}"):
        answer = client.get(place)
        if answer.status_code != 404:
            answer.raise_for_status()
            return answer
    return None


def _season_tracks(client: httpx.Client, pool: ThreadPoolExecutor, basin: str, year: int) -> dict[str, str]:
    """Best-track files of a season's numbered storms, such as al052025."""
    with _lock:
        read, tracks = _tracks.get((basin, year), (0.0, {}))
    if tracks and time.monotonic() - read < TRACKS_FRESH:
        return tracks
    index = _first(client, "bdecks_open", year, "")
    names = sorted(set(re.findall(rf'href="b({basin}[0-4]\d{year})\.dat"', index.text if index is not None else "")))
    files = pool.map(lambda n: _first(client, "bdecks_open", year, f"b{n}.dat"), names)
    tracks = {n: a.text for n, a in zip(names, files, strict=True) if a is not None}
    with _lock:
        _tracks[basin, year] = (time.monotonic(), tracks)
    return tracks


ADT_URL = "https://tropic.ssec.wisc.edu/real-time/adt/"


def storm_adt(when: datetime, lat: float, lon: float) -> np.ndarray | None:
    """CIMSS's ADT estimates of the storm at this place, or None without them. See app/ml/storm_series.py."""
    basins, year = hurricane_models.season_files(when, lat, lon)
    try:
        with httpx.Client(timeout=TIMEOUT, follow_redirects=True) as client, ThreadPoolExecutor(8) as pool:
            near = []
            for basin in basins:
                for name, track in _season_tracks(client, pool, basin, year).items():
                    distance = hurricane_models.track_distance(track, when, lat, lon)
                    if distance <= 3:
                        near.append((distance, name))
            if not near:
                return None
            name = min(near)[1]
            letters = {"al": "L", "ep": "E", "cp": "C", "wp": "W", "io": "AB", "sh": "SP"}[name[:2]]
            # Active storms are on the main page, finished ones in a folder by calendar year
            for folder in ("", f"archive{when.year}/", f"archive{when.year + 1}/"):
                for letter in letters:
                    answer = client.get(f"{ADT_URL}{folder}{name[2:4]}{letter}-list.txt")
                    if answer.status_code == 404:
                        continue
                    answer.raise_for_status()
                    table = read_adt(answer.text)
                    recent = table[np.abs(table[:, 0] - when.timestamp() / 3600) <= 24]
                    # Storm numbers start again every season, so check that it is the same storm
                    if len(recent) and np.median(np.hypot(recent[:, 1] - lat, (recent[:, 2] - lon + 180) % 360 - 180)) <= 6:
                        return table
    except (httpx.HTTPError, ValueError) as error:
        logger.warning("No ADT estimates: %s", type(error).__name__)
    return None


def _cached(key: tuple) -> Any:
    with _lock:
        if key in _cache:
            _cache.move_to_end(key)
        return _cache.get(key)


def _keep(key: tuple, patch: Any) -> Any:
    with _lock:
        _cache[key] = patch
        while len(_cache) > KEEP:
            _cache.popitem(last=False)
    return patch
