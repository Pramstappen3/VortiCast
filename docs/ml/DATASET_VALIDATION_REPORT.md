# VortiCast ML – Dataset Validation Report

## 1. Scope
Validated all datasets under `ml/datasets/raw/` and `ml/data/` without modifying, merging, or overwriting any source or processed files.

## 2. Summary of Datasets
| Dataset | Path | Rows | Columns | Unique Storms | Status |
| --- | --- | ---: | ---: | ---: | --- |
| Satellite Imagery | `ml/datasets/raw/satellite/` | 1,200 images | 8 T-number classes | N/A | **Valid (0 corrupt)**; 4 cross-class exact duplicates |
| HURDAT2 Enriched (`hurricanes.csv`) | `ml/datasets/raw/historical/hurricanes.csv` | 55,230 | 57 | — | **Valid**; North Atlantic only |
| HURDAT2 Atlantic | `ml/datasets/raw/historical/atlantic(1854-2014).csv` | 49,105 | 22 | 1,814 | **Valid**; contains `-999` sentinels |
| HURDAT2 Pacific | `ml/datasets/raw/historical/pacific(1854-2014).csv` | 26,137 | 22 | 1,050 | **Valid**; contains `-999` sentinels |
| IBTrACS Raw (Last 3 Years) | `ml/data/raw/ibtracs.last3years.list.v04r01.csv` | 25,117 | 174 | 413 | **Valid**; active raw source |
| IBTrACS Clean (Last 3 Years) | `ml/data/processed/ibtracs_last3years_clean.csv` | 24,610 | 8 | 412 | **Valid**; active training/eval dataset |

## 3. `.gitignore` Validation (`ml/.gitignore`)
- Verified exclusions for `.venv/`, `__pycache__/`, `.pytest_cache/`, `.ipynb_checkpoints/`, `*.py[cod]`, `.env`, `.env.*` (with `!.env.example`), `data/raw/*`, `data/processed/*`, `saved_models/*`, `*.joblib`, `*.pkl`, `*.pt`.
- Added `*.log` to `ml/.gitignore` to ensure training/evaluation logs are excluded while preserving `ml/datasets/raw/` source datasets.
