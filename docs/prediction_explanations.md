# VortiCast Prediction Update Explanation & Reasoning System

## Overview
`PredictionComparisonService` (`backend-java`) compares consecutive predictions for the **same storm** and **same forecast horizon** using deterministic, evidence-based rules. Explanations describe **measured differences and provenance**—they do **not** claim physical causation.

## Reason Codes & Thresholds
| Reason Code | Trigger Condition |
| :--- | :--- |
| `TRACK_SHIFT` | Haversine displacement > `0.1 km` (`TRACK_SHIFT_THRESHOLD_KM`) |
| `INTENSITY_CHANGE` | `|wind_delta_kts|` > `0.1 kts` (`WIND_CHANGE_THRESHOLD_KTS`) |
| `INPUT_SNAPSHOT_CHANGED` | `previous.input_snapshot_id != current.input_snapshot_id` |
| `TRACK_MODEL_VERSION_CHANGED` | Both track versions present and name or version differs |
| `INTENSITY_MODEL_VERSION_CHANGED` | Both intensity versions present and name or version differs |
| `NO_SIGNIFICANT_CHANGE` | Valid coords/wind present with no changes exceeding thresholds |
| `INSUFFICIENT_COMPARISON_DATA` | Missing coordinates or wind speed on one or both predictions |

## Factor Contributions
`change_attribution` splits the change between two forecasts across seven factors: current wind, wind trend, central pressure, pressure trend, position, movement, and time of year.

- The models are linear, so each contribution is exact. The ML service returns them as `factor_contributions` with every prediction, and the backend stores them in `evaluation_metadata`. The difference between two forecasts is each factor's share of the change.
- `unattributed_wind_kts` is what rounding and the zero-wind limit leave over.
- `imputed_factors` lists factors that relied on default values (35 kt, 1005 mb) because there was no reading within 24 hours. Shorter gaps are filled from nearby readings and are not listed.
- It is `null` when different models produced the two forecasts, or when either was made before contributions were recorded.

## Known Limitations
- Missing historical `intensity_model_version` (`NULL`) is never treated as a model change.
- Predictions with different forecast horizons are rejected with `400 INCOMPATIBLE_FORECAST_COMPARISON`.

