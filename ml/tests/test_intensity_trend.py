"""Tests for the strengthen/hold/weaken measurement."""

from datetime import UTC, datetime, timedelta

import numpy as np

from src.evaluation.intensity_trend import confusion, describe, f1_gain_range, macro_f1, past_change, to_label


def _track(winds, step_hours=6):
    start = datetime(2026, 1, 1, tzinfo=UTC)
    return [{"timestamp_utc": start + timedelta(hours=step_hours * i), "wind_speed_kts": w} for i, w in enumerate(winds)]


def test_changes_at_the_cutoff_count():
    assert to_label(np.array([-10.0, -9.9, 0.0, 9.9, 10.0]), 10.0).tolist() == [0, 1, 1, 1, 2]


def test_past_change_uses_the_reading_24_hours_ago():
    assert past_change(_track([30, 35, 40, 45, 50])) == 20
    assert past_change(_track([None, 35, 40, 45, 50])) == 0  # not known
    assert past_change(_track([30, 50])) == 0  # too short


def test_scores_match_a_hand_count():
    matrix = confusion(np.array([0, 0, 1, 2]), np.array([0, 2, 1, 2]))
    result = describe(matrix)
    assert result["accuracy"] == 0.75 and result["wrong_way"] == 0.25
    assert result["right_when_said"] == {"weaken": 1.0, "hold": 1.0, "strengthen": 0.5}
    assert macro_f1(matrix) == np.mean([2 / 3, 1.0, 2 / 3])


def test_identical_labels_have_no_gain():
    labels = np.array([0, 1, 2, 1])
    assert f1_gain_range(np.array(["a", "a", "b", "b"]), labels, labels, labels, draws=50) == [0.0, 0.0]
