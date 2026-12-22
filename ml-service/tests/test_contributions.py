"""Factor contributions must add up to what the models actually predict."""

from pathlib import Path

import pytest

from app.ml.contributions import compute_factor_contributions
from app.ml.features import extract_features_from_sequence, find_imputed_inputs
from app.services.model_loader import ModelLoader

ARTIFACTS_DIR = Path(__file__).resolve().parents[2] / "ml" / "saved_models"


def _obs(hour: int, lat: float, lon: float, wind: float | None, pressure: float | None) -> dict:
    return {
        "timestamp_utc": f"2023-10-24T{hour:02d}:00:00Z",
        "latitude": lat,
        "longitude": lon,
        "wind_speed_kts": wind,
        "central_pressure_mb": pressure,
    }


EARLIER = [_obs(0, 15.2, -98.4, 65.0, 985.0), _obs(6, 15.8, -99.1, 75.0, 978.0)]
LATER = [*EARLIER, _obs(12, 16.3, -99.9, 95.0, 961.0)]


@pytest.mark.parametrize("version", ["1.0.0", "2.0.0"])
@pytest.mark.parametrize("observations", [EARLIER, LATER])
def test_contributions_sum_to_prediction(version: str, observations: list[dict]) -> None:
    loader = ModelLoader(artifacts_dir=ARTIFACTS_DIR, model_version=version)
    track, intensity = loader.load_track_model(), loader.load_intensity_model()
    features = extract_features_from_sequence(observations)

    parts = compute_factor_contributions(track, intensity, features).values()
    lat, lon = track.predict(features)

    assert sum(p["wind_kts"] for p in parts) == pytest.approx(intensity.predict(features), abs=0.06)
    assert sum(p["latitude_deg"] for p in parts) == pytest.approx(lat, abs=1e-3)
    assert sum(p["longitude_deg"] for p in parts) == pytest.approx(lon, abs=1e-3)


def test_unchanged_factor_contributes_equally_to_both_forecasts() -> None:
    """Changing only pressure must move only the pressure factors."""
    loader = ModelLoader(artifacts_dir=ARTIFACTS_DIR, model_version="2.0.0")
    track, intensity = loader.load_track_model(), loader.load_intensity_model()
    deeper = [EARLIER[0], {**EARLIER[1], "central_pressure_mb": 960.0}]

    a = compute_factor_contributions(track, intensity, extract_features_from_sequence(EARLIER))
    b = compute_factor_contributions(track, intensity, extract_features_from_sequence(deeper))

    moved = {f for f in a if a[f] != b[f]}
    assert moved == {"current_pressure", "pressure_trend"}


def test_imputed_inputs_are_reported() -> None:
    assert find_imputed_inputs(EARLIER) == []
    assert find_imputed_inputs([_obs(0, 15, -98, None, 985.0), EARLIER[1]]) == ["wind_trend"]
    assert find_imputed_inputs([EARLIER[0], _obs(6, 15, -98, 70.0, None)]) == ["current_pressure", "pressure_trend"]
