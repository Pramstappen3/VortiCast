"""Inputs of the model that reads a storm's satellite estimates as a series."""

import math
from datetime import datetime

import numpy as np

HOURS = 72.0  # how far back the series goes
WINDOWS = ((0, 4), (4, 16), (16, 28), (28, 52), (52, 72))
INPUTS = (
    "now", "day_5", "day_10", "day_25", "night_8", "night_25", "both_12", "trend_48", "trend_24", "day_count", "night_count", "highest",
    *(f"{kind}_{a}_{b}" for a, b in WINDOWS for kind in ("day", "night")),
    "abs_lat", "lon", "season_sin", "season_cos",
)
Series = list[tuple[float, float]]  # hours before the image, estimated wind in knots


def _mean(series: np.ndarray, decay: float) -> float:
    if not len(series):
        return math.nan
    share = np.exp(-series[:, 0] / decay)
    return float(share @ series[:, 1] / share.sum())


def _trend(series: np.ndarray, hours: float) -> float:
    s = series[series[:, 0] <= hours]
    if len(s) < 3 or np.ptp(s[:, 0]) <= 6:
        return math.nan
    return float(np.polyfit(-s[:, 0], s[:, 1], 1, w=np.exp(-s[:, 0] / 40))[0])


def features(day: Series, night: Series, latitude: float, longitude: float, when: datetime) -> list[float]:
    """`day` holds the image itself (0 hours ago) and the storm's earlier ones, `night` the infrared images taken at night."""
    d, n = (np.array([x for x in s if 0 <= x[0] <= HOURS], float).reshape(-1, 2) for s in (day, night))
    now = d[d[:, 0] == 0]
    both = np.concatenate([d, n])
    f = [
        float(now[0, 1]), _mean(d, 5), _mean(d[d[:, 0] <= 36], 10), _mean(d, 25), _mean(n, 8), _mean(n, 25), _mean(both, 12),
        _trend(both, 48), _trend(both, 24), len(d), len(n), float(both[:, 1].max()),
    ]
    for a, b in WINDOWS:
        for s in (d, n):
            part = s[(s[:, 0] >= a) & (s[:, 0] < b), 1]
            f.append(float(part.mean()) if len(part) else math.nan)
    season = 2 * math.pi * when.timetuple().tm_yday / 365.25
    return [*f, abs(latitude), longitude, math.sin(season), math.cos(season)]
