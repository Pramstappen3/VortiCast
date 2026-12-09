# VortiCast – Project Root Structure Audit

## 1. Current Repository Structure

```text
VortiCast/
├── backend-java/          # Java 21 + Spring Boot 3.4 primary backend (Flyway V1–V8)
├── ml-service/            # Python + FastAPI ML inference microservice (.venv, pyrefly.toml)
├── ml/                    # Python ML research, preprocessing, training, evaluation
│   ├── data/              # Active IBTrACS raw & processed datasets
│   ├── datasets/          # Satellite & historical CSV datasets + processed satellite splits
│   ├── docs/              # ML-specific dataset/model/leakage audit reports & Kaggle docs
│   ├── evaluation/        # EMPTY placeholder
│   ├── evaluation_reports/# JSON evaluation reports (v1.0.0, v2.0.0)
│   ├── models/            # EMPTY placeholder
│   ├── notebooks/         # Jupyter notebooks
│   ├── preprocessing/     # EMPTY placeholder
│   ├── saved_models/      # Serialized .joblib models & v2 metadata
│   ├── src/               # Active Python ML package (preprocessing, training, evaluation)
│   ├── tests/             # Pytest suite (23 tests)
│   └── training/          # EMPTY placeholders (image_classification, intensity_prediction, trajectory_prediction)
├── frontend/              # React 18 + TypeScript + Vite dashboard
├── docs/                  # Architecture, database, environmental, and audit docs
├── backups/               # Ignored local backup of legacy vorticast.db
├── docker-compose.yml     # db, ml-service, backend-java, frontend
├── .env / .env.example    # Root Docker Compose & shared environment variables
├── .gitignore             # Root Git exclusions
└── README.md              # Project overview & setup
```

## 2. Proposed Clean Repository Structure

Retain the exact four-component architecture (`frontend/`, `backend-java/`, `ml-service/`, `ml/`) plus `docs/` and `docker-compose.yml`, while:
1. Removing the 6 empty placeholder directories under `ml/` (`evaluation/`, `models/`, `preprocessing/`, and `training/{image_classification,intensity_prediction,trajectory_prediction}/`) and `ml/.ipynb_checkpoints/`.
2. Centralizing ML audit/architecture reports (or linking them cleanly from `docs/`) while keeping dataset-specific documentation (`about.md`, `KAGGLE.md`, `data_dictionary.csv`) in `ml/docs/`.
3. Keeping component-scoped `.env.example` files (`/.env.example`, `backend-java/.env.example`, `ml-service/.env.example`, `ml/.env.example`, `frontend/.env.example`) since each targets a distinct runtime.

## 3. Files and Directories Recommended for Relocation

| Current Path | Proposed Path | Reason |
| --- | --- | --- |
| `ml/docs/{DATA_LEAKAGE_REPORT,DATASET_VALIDATION_REPORT,EXISTING_MODEL_AUDIT,HISTORICAL_DATA_AUDIT,ML_STRUCTURE_RECOMMENDATIONS,SATELLITE_IMAGE_AUDIT}.md` | `docs/ml/` (optional) | Centralizes audit reports under `docs/` while keeping `ml/docs/` for dataset-specific references (`KAGGLE.md`, `about.md`, `data_dictionary.csv`, PDFs). |
| `ml/datasets/processed/satellite/{SATELLITE_PREPROCESSING_REPORT,SATELLITE_PHASE_1_FINAL_VERIFICATION}.md` | `docs/ml/` (optional) | Separates human-readable reports from generated image/CSV/JSON data directories. |

## 4. Files and Directories Recommended for Deletion

- `ml/.ipynb_checkpoints/` — Empty Jupyter checkpoint directory (already gitignored).
- Root `.pytest_cache/` and `.ruff_cache/` — Local tool caches (already gitignored, safe to clean locally anytime).

## 5. Empty Directories That Can Be Removed

1. `ml/evaluation/` (superseded by `ml/src/evaluation/`)
2. `ml/models/` (superseded by `ml/src/models/` and `ml/saved_models/`)
3. `ml/preprocessing/` (superseded by `ml/src/preprocessing/`)
4. `ml/training/image_classification/` (superseded by `ml/src/training/`)
5. `ml/training/intensity_prediction/` (superseded by `ml/src/training/`)
6. `ml/training/trajectory_prediction/` (superseded by `ml/src/training/`)

*(Note: `ml/datasets/processed/historical/` is empty because historical preprocessing has not been run yet — keep or populate in Phase 2.)*

## 6. Configuration & Environment-File Recommendations

- **`.env.example` files (5 total)**: Each serves a distinct component (`/` for Docker Compose, `backend-java/`, `ml-service/`, `ml/`, `frontend/`) and should **all be retained**.
- **`.gitignore`**: Root `.gitignore` is clean and properly excludes `.env`, `.venv/`, `backups/`, `*.db`, `backend-java/target/`, `node_modules/`, and caches.
- **`README.md` files**: Component `README.md` files (`/` root, `backend-java/README.md`, `ml-service/README.md`, `ml/README.md`) are appropriately located.

## 7. Git Hygiene Recommendations

- Verified via `git ls-files`: **0** `.env`, `target/`, `node_modules/`, `.venv/`, `__pycache__/`, or `.db` files are tracked by Git.
- Never commit `.env`, `backups/`, `ml/datasets/processed/satellite/train|validation|test/`, or `ml/saved_models/*.joblib` unless intentionally versioned.

## 8. Potential Risks & Dependencies

- Removing empty `ml/{evaluation,models,preprocessing,training}` directories has **zero** code or import impact (`ml/src/` is the only active package).
- Moving `ml/docs/*.md` or `ml/datasets/processed/satellite/*.md` to `docs/ml/` only requires updating markdown links if referenced.

## 9. Phased Cleanup Plan

1. **Step 1**: Remove the 6 empty placeholder directories under `ml/` and `ml/.ipynb_checkpoints/`.
2. **Step 2 (Optional)**: Move ML audit/verification markdown reports into `docs/ml/` and update links.
3. **Step 3**: Re-run `cd ml && .venv/bin/python -m pytest tests/ -v` to confirm zero regressions.
