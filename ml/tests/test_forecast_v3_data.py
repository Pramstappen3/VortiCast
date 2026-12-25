"""Tests for the training table of the v3 forecast models."""

from datetime import UTC, datetime, timedelta

import numpy as np
import pytest

from src.preprocessing.live_image_collector import HALF, parts
from src.preprocessing.tcir_preprocessor import wind_to_class
from src.training.forecast_v3.data import _rows
from src.training.satellite_live.train import soft_labels


def storm(n: int, wind=lambda i: 40.0 + i) -> list[dict]:
    start = datetime(2024, 8, 1, tzinfo=UTC)
    return [{"timestamp_utc": start + timedelta(hours=6 * i), "latitude": 15 + 0.3 * i, "longitude": 140 - 0.5 * i,
             "wind_speed_kts": wind(i), "central_pressure_mb": 990.0, "basin": "WP"} for i in range(n)]


def test_target_is_exactly_24_hours_later():
    rows = _rows(("A", storm(8), False))
    assert len(rows) == 3  # positions 1 to 3 have a position 24 hours later
    assert rows[0]["to_wind"] == 45.0
    assert rows[0]["dy"] == pytest.approx(4 * 0.3 * 111.195, abs=0.1)


def test_inputs_do_not_change_when_the_future_changes():
    a = _rows(("A", storm(8), False))[0]
    b = _rows(("A", storm(8, lambda i: 40.0 + i if i < 2 else 150.0), False))[0]
    same = [k for k in a if k != "to_wind"]
    assert all(a[k] == b[k] or (np.isnan(a[k]) and np.isnan(b[k])) for k in same if isinstance(a[k], float))
    assert b["to_wind"] == 150.0


def test_image_request_is_split_at_the_date_line():
    day = datetime(2024, 8, 1)
    two = parts({"lon": 178.0, "day": day})
    assert [p[2].day for p in two] == [1, 31]
    assert sum(east - west for west, east, _ in two) == pytest.approx(2 * HALF)
    assert len(parts({"lon": 140.0, "day": day})) == 1


def test_soft_labels_centre_on_the_recorded_class():
    p = soft_labels(np.array([45.0, 90.0, 170.0]))
    assert p.sum(1) == pytest.approx(np.ones(3))
    assert p.argmax(1).tolist() == wind_to_class(np.array([45.0, 90.0, 170.0])).tolist()
