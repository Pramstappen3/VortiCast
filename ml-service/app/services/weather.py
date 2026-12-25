"""The weather forecasts around a storm: GFS from NOAA's public archive and AIFS and IFS from ECMWF's."""

import logging
import threading
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from datetime import UTC, datetime

import httpx
import numpy as np

from app.ml import ecmwf
from app.ml.gfs import LEADS, cut, load_run, run_for

logger = logging.getLogger("vorticast.ml.weather")

FIRST = datetime(2021, 3, 24, tzinfo=UTC)  # older runs have another layout and another GFS version
ECMWF_FIRST = datetime(2024, 1, 16, tzinfo=UTC)
TIMEOUT = httpx.Timeout(8, connect=4)
KEEP = 64

_cache: OrderedDict[tuple, np.ndarray] = OrderedDict()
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


def _cached(key: tuple) -> np.ndarray | None:
    with _lock:
        if key in _cache:
            _cache.move_to_end(key)
        return _cache.get(key)


def _keep(key: tuple, patch: np.ndarray) -> np.ndarray:
    with _lock:
        _cache[key] = patch
        while len(_cache) > KEEP:
            _cache.popitem(last=False)
    return patch
