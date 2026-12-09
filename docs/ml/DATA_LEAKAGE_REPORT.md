# VortiCast ML – Data Leakage Report

## 1. Current Training & Inference Assessment
- **`ml/src/training/pipeline.py` & `train_v2.py`**:
  - Uses storm-aware chronological splitting (`SID`-grouped, chronological by storm start time) so no storm appears in both train/val and test.
  - `StandardScaler` in `v2.0.0` is fitted strictly on the training partition.
  - Features (`FEATURE_NAMES`, 16 features) are derived strictly from `t-1` and `t` observations (`curr_lat`, `curr_lon`, `prev_lat`, `prev_lon`, `lat_diff`, `lon_diff`, `distance_traveled_km`, `bearing_deg`, `translation_speed_kmh`, `curr_wind_speed_kts`, `prev_wind_speed_kts`, `wind_speed_change_kts`, `curr_pressure_mb`, `pressure_change_mb`, `day_of_year`, `forecast_horizon_hours`).
- **No future-information leakage** was found in `ml/src/training/` or `ml-service/app/ml/features.py`.

## 2. Leakage Risks to Guard Against in Future Work
1. **Storm-level aggregates**: Never use storm-max intensity, peak category, or total storm duration as input features.
2. **Satellite cross-class duplicates**: The 4 exact duplicate images (`Nigel`, `Tanya`, `Billy-Lila`, `Jaminy`) span adjacent T-number folders; random image splitting would leak identical images across train/test. Always split satellite images by **storm + year** (storm-aware split).
3. **Target construction**: Continue constructing targets strictly at `t + forecast_horizon_hours` from the same `SID` without interpolating across future observations.
