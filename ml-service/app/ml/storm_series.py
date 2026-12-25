"""Inputs of the model that adds a storm's earlier passes and CIMSS's ADT estimates to the wind of a satellite image.

ADT is the Advanced Dvorak Technique of the University of Wisconsin: automatic estimates from geostationary infrared images,
about every half hour. https://tropic.ssec.wisc.edu/real-time/adt/ Training uses this code too.
"""

import math
import re
from datetime import UTC, datetime

import numpy as np

HOURS = 72.0  # how far back both series go
ADT_DELAY = 0.5  # hours until an estimate is on the page
ADT_FRESH = 12.0  # hours after which the last estimate is not used any more
WINDOWS = ((0, 4), (4, 16), (16, 28), (28, 52), (52, 72))
OWN = (
    "now", "day_5", "day_10", "day_25", "trend_48", "trend_24", "count", "highest", *(f"day_{a}_{b}" for a, b in WINDOWS),
    "abs_lat", "lon", "season_sin", "season_cos",
)
ADT = (
    "adt_age", "adt_wind", "adt_ci", "adt_pressure", "adt_final_t", "adt_adjusted_t", "adt_raw_t", "adt_centre", "adt_cloud",
    "adt_scene", "adt_microwave", "adt_wind_3", "adt_wind_6", "adt_wind_12", "adt_wind_24", "adt_adjusted_t_3", "adt_adjusted_t_6",
    "adt_raw_t_6", "adt_raw_t_12", "adt_centre_6", "adt_centre_24", "adt_cloud_12", "adt_trend_12", "adt_trend_24",
    "adt_highest_24", "adt_eye_12",
)
INPUTS = OWN + ADT
Series = list[tuple[float, float]]  # hours before the image, estimated wind in knots

SCENES = {"EYE": 0, "PINHOLE": 0, "LARGE": 0, "CDO": 1, "UNIFRM": 1, "EMBC": 2, "IRRCDO": 3, "CRVBND": 4, "SHEAR": 5}
MONTHS = {m: i for i, m in enumerate("JAN FEB MAR APR MAY JUN JUL AUG SEP OCT NOV DEC".split(), 1)}
_NUMBER = re.compile(r"-?\d+\.?\d*")
_OLD_WIND = re.compile(r"(\d+\.\d)/\s*[+-]\s*\d+\.\d\s*/\s*(\d+\.\d)")
_PLACE = re.compile(r"(-?\d+\.\d\d)\s+(-?\d+\.\d\d)\s+[A-Z/0-9]+")
_TEMPERATURES = re.compile(r"\s(ON|OFF|FLG|N/A)\s+(ON|OFF|FLG|N/A)?.*?(-?\d+\.\d\d|N/A)\s+(-?\d+\.\d\d|N/A)\s+[A-Z]")
_MICROWAVE = re.compile(r"\s(?:N/A|\d+|-\d+)\s+(N/A|-?\d+\.?\d*)\s+-?\d+\.\d\d\s+-?\d+\.\d\d\s+[A-Z/0-9]+")


def _number(text: str) -> float:
    return float(text) if _NUMBER.fullmatch(text) else math.nan


def read_adt(text: str) -> np.ndarray:
    """One row per estimate: hours since 1970, latitude, longitude, CI, pressure, wind, final T, adjusted T, raw T, temperature
    of the centre and of the cloud around it, scene, microwave score."""
    rows = []
    for line in text.splitlines():
        line = _OLD_WIND.sub(r"\1  \2", line)  # files from before 2010
        c = line.split()
        if len(c) < 15 or not re.fullmatch(r"\d{4}[A-Z]{3}\d{2}", c[0]) or not re.fullmatch(r"\d{6}", c[1]):
            continue
        try:
            time = datetime(int(c[0][:4]), MONTHS[c[0][4:7]], int(c[0][7:]), int(c[1][:2]), int(c[1][2:4]), tzinfo=UTC)
        except (ValueError, KeyError):
            continue
        values = [_number(x) for x in c[2:8]]
        place = _PLACE.findall(line)
        if not place or not values[2] >= 15:  # no estimate over land
            continue
        heat, microwave = _TEMPERATURES.search(line), _MICROWAVE.search(line)
        scene = next((n for k, n in SCENES.items() if any(x.startswith(k) for x in c[8:])), 9)
        rows.append((
            time.timestamp() / 3600, float(place[-1][0]), -float(place[-1][1]), *values,
            _number(heat[3]) if heat else math.nan, _number(heat[4]) if heat else math.nan, scene,
            _number(microwave[1]) if microwave else math.nan,
        ))
    return np.array(rows, float).reshape(-1, 13)


def _mean(values: np.ndarray) -> float:
    values = values[~np.isnan(values)]
    return float(values.mean()) if len(values) else math.nan


def adt_features(adt: np.ndarray | None, when: datetime) -> list[float]:
    """Only estimates that were on the page at that time."""
    nothing = [math.nan] * len(ADT)
    if adt is None or not len(adt):
        return nothing
    age = when.timestamp() / 3600 - adt[:, 0]
    keep = (age >= ADT_DELAY) & (age < HOURS)
    a, age = adt[keep], age[keep]
    if not len(a) or age.min() > ADT_FRESH:
        return nothing
    order = np.argsort(-age, kind="stable")
    a, age = a[order], age[order]

    def mean(column: int, hours: float) -> float:
        return _mean(a[age <= hours, column])

    def trend(hours: float) -> float:
        m = age <= hours
        return float(np.polyfit(-age[m], a[m, 5], 1)[0]) if m.sum() > 3 and np.ptp(age[m]) > 3 else math.nan

    last, day = a[-1], a[age <= 24, 5]
    return [
        float(age[-1]), *(float(last[k]) for k in (5, 3, 4, 6, 7, 8, 9, 10, 11, 12)),
        mean(5, 3), mean(5, 6), mean(5, 12), mean(5, 24), mean(7, 3), mean(7, 6), mean(8, 6), mean(8, 12),
        mean(9, 6), mean(9, 24), mean(10, 12), trend(12), trend(24), float(day.max()), _mean((a[age <= 12, 11] == 0).astype(float)),
    ]


def own_features(passes: Series, latitude: float, longitude: float, when: datetime) -> list[float]:
    """`passes` holds the image itself (0 hours ago) and the storm's earlier ones."""
    d = np.array([x for x in passes if 0 <= x[0] <= HOURS], float).reshape(-1, 2)

    def mean(decay: float, hours: float = HOURS) -> float:
        m = d[:, 0] <= hours
        share = np.exp(-d[m, 0] / decay)
        return float(share @ d[m, 1] / share.sum())

    def trend(hours: float) -> float:
        s = d[d[:, 0] <= hours]
        if len(s) < 3 or np.ptp(s[:, 0]) <= 6:
            return math.nan
        return float(np.polyfit(-s[:, 0], s[:, 1], 1, w=np.exp(-s[:, 0] / 40))[0])

    season = 2 * math.pi * when.timetuple().tm_yday / 365.25
    return [
        float(d[d[:, 0] == 0][0, 1]), mean(5), mean(10, 36), mean(25), trend(48), trend(24), len(d), float(d[:, 1].max()),
        *(_mean(d[(d[:, 0] >= a) & (d[:, 0] < b), 1]) for a, b in WINDOWS),
        abs(latitude), longitude, math.sin(season), math.cos(season),
    ]


def features(passes: Series, adt: np.ndarray | None, latitude: float, longitude: float, when: datetime) -> list[float]:
    return own_features(passes, latitude, longitude, when) + adt_features(adt, when)
