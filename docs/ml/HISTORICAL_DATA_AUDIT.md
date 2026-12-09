# VortiCast ML – Historical Data Audit

## 1. Dataset Inventory & Statistics
- **`ml/datasets/raw/historical/hurricanes.csv`**: 55,230 rows × 57 cols, 0 exact duplicate rows, North Atlantic only (`55,230`), no `-999` sentinels.
- **`ml/datasets/raw/historical/atlantic(1854-2014).csv`**: 49,105 rows × 22 cols, 1,814 unique `ID`s, 0 exact duplicate rows; `-999` sentinels in `Minimum Pressure` (30,669) and wind-radii columns (43,184 each).
- **`ml/datasets/raw/historical/pacific(1854-2014).csv`**: 26,137 rows × 22 cols, 1,050 unique `ID`s, 0 exact duplicate rows; `-999` sentinels in `Minimum Pressure` (12,804) and wind-radii columns (19,750 each).
- **`ml/data/raw/ibtracs.last3years.list.v04r01.csv`**: 25,117 rows × 174 cols, 413 unique `SID`s, `2023-01-04 18:00:00` to `2026-11-24 06:00:00`, basins `WP` (7,259), `SI` (5,929), `EP` (4,831), `SP` (2,168), `NI` (1,282), `NaN` (3,648 — North Atlantic `NA` parsed as `NaN` by pandas `na_values`!).
- **`ml/data/processed/ibtracs_last3years_clean.csv`**: 24,610 rows × 8 cols (`SID, NAME, BASIN, ISO_TIME, LAT, LON, WMO_WIND, WMO_PRES`), 412 unique `SID`s, `2023-01-04` to `2026-11-24`.

## 2. IBTrACS vs. HURDAT2 Comparison & Overlap
- **Temporal**: HURDAT2 (`atlantic`/`pacific`) covers `1851/1949–2015`; IBTrACS (`last3years`) covers `2023–2026`. **Zero temporal overlap** between these two sets.
- **Recommendation**: Keep HURDAT2 and IBTrACS separate; do not merge them without explicit agency/unit harmonization.
