# VortiCast ML – Structure & Next-Step Recommendations

## 1. Directory Overlap Observations (No Deletions Performed)
- Active Python ML code resides in `ml/src/{evaluation,models,prediction,preprocessing,training}/`, `ml/data/`, `ml/saved_models/`, and `ml/evaluation_reports/`.
- Placeholder directories `ml/evaluation/`, `ml/models/`, `ml/preprocessing/`, `ml/training/{image_classification,intensity_prediction,trajectory_prediction}/`, and `ml/datasets/processed/{historical,satellite}/` are currently empty.

## 2. Recommendations Before Model Development
1. **Satellite preprocessing**: Implement storm-grouped train/val/test splitting, deduplicate the 4 cross-class exact duplicates, and resize oversized images (`> 89.4M` pixels) to a fixed resolution (e.g., `224x224` or `384x384`).
2. **IBTrACS `NA` basin parsing**: When reading `ibtracs*.csv` with pandas, pass `keep_default_na=False` (or explicit `na_values`) so North Atlantic `"NA"` is not parsed as `NaN` (3,648 rows affected).
3. **Preserve `v1.0.0` production default**: Keep `ml-service` pinned to `1.0.0` until any new model is evaluated and promoted through Java governance.
