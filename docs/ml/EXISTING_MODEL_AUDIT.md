# VortiCast ML – Existing Model & Evaluation Audit

## 1. Serialized Artifacts (`ml/saved_models/`)
All 4 `.joblib` artifacts load cleanly and report `is_fitted=True`:
- **`baseline_track_model.joblib`**: `BaselineMLTrackModel` (`v1.0.0`), unscaled `Ridge`, predicts `(delta_lat, delta_lon)` from 16 `FEATURE_NAMES`.
- **`baseline_intensity_model.joblib`**: `BaselineMLIntensityModel` (`v1.0.0`), unscaled `Ridge`, predicts `delta_wind` from 16 `FEATURE_NAMES`.
- **`baseline_track_model_v2.joblib`**: `VersionedTrackModel` (`v2.0.0`), `StandardScaler + Ridge(alpha=0.01)`.
- **`baseline_intensity_model_v2.joblib`**: `VersionedIntensityModel` (`v2.0.0`), `StandardScaler + Ridge(alpha=500.0)`.
- **Metadata**: `ml/saved_models/baseline_models_v2.meta.json` documents `v2.0.0` training on `ibtracs_last3years_clean.csv` (230 train / 58 val / 124 test storms).

## 2. Evaluation Reports (`ml/evaluation_reports/`)
Both reports evaluate on the identical 124-storm chronological holdout (`ibtracs_last3years_clean.csv`, `test` split, `24h` horizon, `6,211` track samples, `1,286` wind samples):
- `eval_20261129T085750Z_b4c54921.json` (`v1.0.0`): Track MAE `353.93 km`, Wind MAE `39.46 kts`, Wind RMSE `43.02 kts`.
- `eval_20261129T090335Z_68ee95af.json` (`v2.0.0`): Track MAE `180.68 km`, Wind MAE `12.78 kts`, Wind RMSE `18.14 kts`.
