"""Fills missing wind and pressure in the two observations the models use.

IBTrACS positions are 3-hourly but wind and pressure are often only 6-hourly, so the last
two rows usually have a gap. Positions are left alone: the models learned movement from
consecutive rows, and dropping incomplete rows made held-out track error worse.
"""

from datetime import datetime
from typing import Any

from app.ml.features import hours_between, parse_to_utc

MAX_FILL_HOURS = 24.0
_COLUMNS = ("wind_speed_kts", "central_pressure_mb")


def fill_missing_readings(observations: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Returns sorted copies with gaps in the last two rows filled from readings within 24 hours.

    A gap between two readings is interpolated over time. Otherwise the last reading is
    carried forward. Values stay missing when no reading is recent enough.
    """
    rows = sorted((dict(o) for o in observations), key=lambda o: parse_to_utc(o["timestamp_utc"]))
    if len(rows) < 2:
        return rows
    times = [parse_to_utc(o["timestamp_utc"]) for o in rows]
    for column in _COLUMNS:
        values = [o.get(column) for o in rows]
        for i in (len(rows) - 2, len(rows) - 1):
            if values[i] is None:
                rows[i][column] = _estimate(values, times, i)
    return rows


def _estimate(values: list[float | None], times: list[datetime], i: int) -> float | None:
    before = next((j for j in range(i - 1, -1, -1) if values[j] is not None), None)
    if before is None or hours_between(times[before], times[i]) > MAX_FILL_HOURS:
        return None
    start = float(values[before])
    after = next((j for j in range(i + 1, len(values)) if values[j] is not None), None)
    if after is None:
        return start
    gap = hours_between(times[before], times[after])
    if gap <= 0 or gap > MAX_FILL_HOURS:
        return start
    return start + (float(values[after]) - start) * hours_between(times[before], times[i]) / gap
