"""Missing readings must be estimated from nearby ones instead of fixed defaults."""

from app.ml.features import find_imputed_inputs
from app.ml.gap_filling import fill_missing_readings


def _obs(day: int, hour: int, wind: float | None, pressure: float | None = 990.0) -> dict:
    return {
        "timestamp_utc": f"2023-01-{day:02d}T{hour:02d}:00:00Z",
        "latitude": -14.0,
        "longitude": 55.0,
        "wind_speed_kts": wind,
        "central_pressure_mb": pressure,
    }


def _winds(observations: list[dict]) -> list[float | None]:
    return [o["wind_speed_kts"] for o in fill_missing_readings(observations)]


def test_gap_between_readings_is_interpolated() -> None:
    assert _winds([_obs(18, 0, 30.0), _obs(18, 3, None), _obs(18, 6, 40.0)]) == [30.0, 35.0, 40.0]


def test_missing_latest_reading_is_carried_forward() -> None:
    assert _winds([_obs(18, 0, 90.0), _obs(18, 3, 95.0), _obs(18, 6, None)]) == [90.0, 95.0, 95.0]


def test_two_missing_readings_use_the_last_known_one() -> None:
    assert _winds([_obs(18, 0, 90.0), _obs(18, 3, None), _obs(18, 6, None)]) == [90.0, 90.0, 90.0]


def test_old_readings_are_not_reused() -> None:
    filled = fill_missing_readings([_obs(16, 0, 90.0), _obs(18, 3, None), _obs(18, 6, None)])
    assert filled[-1]["wind_speed_kts"] is None
    assert find_imputed_inputs(filled) == ["current_wind", "wind_trend"]


def test_input_is_not_modified() -> None:
    observations = [_obs(18, 0, 30.0), _obs(18, 3, None), _obs(18, 6, 40.0)]
    fill_missing_readings(observations)
    assert observations[1]["wind_speed_kts"] is None
