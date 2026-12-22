# VortiCast

> **AI-Assisted Tropical Cyclone Monitoring, Prediction, and Analysis Platform**

[![Python Version](https://img.shields.io/badge/python-3.11%20%7C%203.12%20%7C%203.14-blue.svg)](https://www.python.org/)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://openjdk.org/projects/jdk/21/)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.110+-green.svg)](https://fastapi.tiangolo.com/)
[![Code Style](https://img.shields.io/badge/code%20style-ruff-000000.svg)](https://github.com/astral-sh/ruff)

---

## 1. Project Overview & Educational Disclaimer

**VortiCast** is an educational and research prototype designed for analyzing historical tropical cyclone tracks, producing experimental track and intensity forecasts, and explaining why consecutive model forecasts shift over time. It also includes an **experimental** satellite image classifier (EfficientNetB0) that estimates Dvorak-style T-numbers.

> [!CAUTION]
> **Research and Educational Prototype Notice:**
> VortiCast is **not** an operational meteorological agency or official weather warning system. Never describe unvalidated model output as an official cyclone warning or use it for emergency life/property decisions.

### Core Capabilities
- **Historical Cyclone Ingestion:** Robust CSV parsing supporting NOAA IBTrACS formats, schema validation, coordinate sanity checks, and duplicate detection.
- **Track & Intensity Analytics:** Cumulative track distance, translation speed, forward bearings, intensity trends, and duration statistics.
- **Experimental ML Forecasting:** Supervised baseline models (Ridge regression on velocity displacements and intensity deltas) and constant-motion / persistence benchmarks.
- **Immutable Forecast Versioning:** Every prediction is versioned with issuance timestamps, forecast horizon, and input observation snapshot provenance.
- **Explainable Forecast Differences:** Quantifies track shifts (in kilometers via great-circle geodesic calculation), wind speed differences, changed input features, and version updates between successive forecast runs, coupled with honest scientific limitations to prevent unsupported causal claims.
- **Experimental Satellite Classification:** EfficientNetB0 T-number classification of uploaded satellite images, with admin-only upload and analysis history. Not validated for operational use (see Section 6).
- **Admin-Only Management:** Administrators sign in to manage cyclones, satellite imagery, user accounts, and audit logs. Public users can view data without signing in.

---

## 2. Architecture & Directory Structure

```text
VortiCast/
├── backend-java/                # Primary Java 21 + Spring Boot 3.4 backend (port 8000)
│   ├── src/main/java/com/vorticast/
│   │   ├── controller/          # REST controllers (storms, predictions, analytics, admin, internal ingestion)
│   │   ├── service/             # Business logic, analytics, prediction orchestration & explanations
│   │   ├── client/              # HTTP RestClient to the Python ML service
│   │   ├── config/              # Security filters (RBAC, internal token), CORS, ML client settings
│   │   ├── entity/              # JPA entities (Storm, Observation, Prediction, SatelliteImage, ...)
│   │   ├── repository/          # Spring Data JPA repositories
│   │   └── exception/           # Domain exceptions & global error handler
│   ├── src/main/resources/
│   │   ├── application.yml      # Spring Boot & PostgreSQL configuration
│   │   └── db/migration/        # Flyway SQL migrations (V1 through V9)
│   ├── pom.xml                  # Maven build & dependencies
│   ├── Dockerfile               # Java backend container
│   └── .env.example             # Java backend environment template
├── ml-service/                  # Standalone Python + FastAPI ML inference service (port 8001)
│   ├── app/
│   │   ├── api/endpoints/       # Health, predictions, environmental features, satellite classification
│   │   ├── ml/                  # Feature extraction & baseline models
│   │   ├── schemas/             # Pydantic request/response contracts
│   │   └── services/            # Model loader, inference, and EfficientNetB0 satellite classifier
│   ├── tests/                   # Automated ML service tests
│   ├── requirements.txt         # Inference dependencies (FastAPI, scikit-learn, torch, torchvision)
│   ├── Dockerfile               # ML service container
│   └── .env.example             # ML service environment template
├── frontend/                    # React 18 + Vite + TypeScript dashboard
│   ├── src/
│   │   ├── components/          # Reusable UI cards, maps, charts, and layouts
│   │   ├── pages/               # Dashboard, Live Cyclones, Predictions, Analytics, Admin, etc.
│   │   ├── services/            # API client and meteorological services
│   │   ├── types/               # TypeScript interfaces
│   │   ├── mocks/               # Benchmark demonstration dataset
│   │   ├── App.tsx              # Main routing
│   │   └── main.tsx             # Application bootstrap
│   ├── package.json             # Frontend dependencies and build scripts
│   ├── vite.config.ts           # Vite configuration
│   ├── tailwind.config.js       # Tailwind CSS styling configuration
│   └── .env.example             # Frontend environment template
├── ml/                          # Offline machine learning & research environment
│   ├── configs/                 # Training configuration (EfficientNetB0)
│   ├── data/                    # IBTrACS raw, processed, and external data
│   ├── datasets/                # Satellite image datasets and manifests
│   ├── docs/                    # Dataset documentation
│   ├── evaluation_reports/      # JSON evaluation reports
│   ├── notebooks/               # EDA and experimentation Jupyter notebooks
│   ├── saved_models/            # Serialized model weights and trained artifacts (not in git)
│   ├── scripts/                 # Training entry points
│   ├── src/                     # ML modules (preprocessing, models, training, evaluation, prediction)
│   ├── tests/                   # Unit and integration tests
│   ├── requirements.txt         # Pinned research dependencies
│   ├── verify_env.py            # Environment and package verification script
│   ├── .env.example             # ML environment configuration template
│   └── README.md                # ML module documentation
├── docs/                        # Audit, verification, and ML phase reports
├── docker-compose.yml           # PostgreSQL, ML service, backend, and frontend containers
├── .gitignore                   # Root gitignore
└── README.md                    # Project documentation
```

---

## 3. Getting Started & Installation

### Prerequisites
- Java 21 and Maven (backend).
- Python 3.11 or newer (ML service and research environment; tested with 3.11, 3.12, 3.14).
- Node.js 18+ and npm (frontend).
- Docker and Docker Compose (recommended for PostgreSQL, or for running all services).

### Main Backend Setup (`backend-java/`)
1. Navigate to the `backend-java/` directory and create your local environment file:
   ```bash
   cd backend-java
   cp .env.example .env
   ```
2. Start PostgreSQL 16 from the repository root (`docker compose up -d db`). Flyway applies migrations V1–V9 on startup.
3. Run the test suite:
   ```bash
   mvn test
   ```

### ML Inference Service Setup (`ml-service/`)
1. Navigate to `ml-service/` and create your local environment file:
   ```bash
   cd ml-service
   cp .env.example .env
   ```
2. Install dependencies (`pip install -r requirements.txt`), make sure the baseline `.joblib` artifacts are present in `ml/saved_models/` (see Section 6), then run:
   ```bash
   uvicorn app.main:app --host 0.0.0.0 --port 8001
   ```

### Frontend Setup
1. Navigate to the `frontend/` directory and install dependencies:
   ```bash
   cd frontend
   npm ci
   ```
2. Create your local frontend environment file from the template:
   ```bash
   cp .env.example .env
   ```
3. Configure frontend environment variables in `frontend/.env`:
   * **`VITE_API_BASE_URL`**: Target backend API URL (default when empty: `http://<current-host>:8000/api/v1`). Change this if the backend runs on a different host or port.
   * **`VITE_USE_MOCK_DATA`**:
     * `true` (the value in `.env.example`) shows the built-in demonstration dataset.
     * `false` connects directly to the live backend and surfaces errors instead of falling back to mock data. The Docker Compose frontend uses `false`.
   * **`VITE_MAP_TILE_URL`** & **`VITE_MAP_ATTRIBUTION`**: Optional custom map tile server configuration.

### Machine Learning Environment Setup (`ml/`)
1. Navigate to the `ml/` directory and create an isolated Python virtual environment:
   ```bash
   cd ml
   python3 -m venv .venv
   source .venv/bin/activate      # Linux / macOS
   # .venv\Scripts\activate.bat   # Windows (Command Prompt)
   ```
2. Install the research dependencies and create your local configuration:
   ```bash
   pip install -r requirements.txt
   cp .env.example .env
   ```
3. Verify the environment:
   ```bash
   python verify_env.py
   ```

---

## 4. Running the Applications

### Docker Compose (all services)
```bash
cp .env.example .env            # repository root; set POSTGRES_PASSWORD (required)
docker compose up -d --build
```
The compose file starts PostgreSQL, the ML service, the Java backend, and the frontend. It mounts `ml/saved_models/` read-only into the ML service.

### Local development
Start the Java backend (port 8000):
```bash
cd backend-java
mvn spring-boot:run
```
Start the ML service (port 8001) in a separate terminal, from `ml-service/`:
```bash
uvicorn app.main:app --host 0.0.0.0 --port 8001
```
Start the frontend dev server (port 5173), from `frontend/`:
```bash
npm run dev
```

Once running:
- **Backend health**: [http://localhost:8000/api/v1/health](http://localhost:8000/api/v1/health)
- **ML service health**: [http://localhost:8001/ml/v1/health](http://localhost:8001/ml/v1/health)
- **Dashboard**: [http://localhost:5173/](http://localhost:5173/)

---

## 5. Dataset Ingestion

VortiCast ingests historical best-track data from **NOAA IBTrACS** ([NOAA NCEI IBTrACS Archive](https://www.ncei.noaa.gov/products/international-best-track-archive)). The pipeline has three stages, all run from `ml/`:

1. **Acquire** the raw IBTrACS file (`src/preprocessing/ibtracs_acquisition.py`, options `--url`, `--raw-dir`, `--force`).
2. **Clean** it into a processed CSV (`src/preprocessing/ibtracs_cleaner.py`). This step validates coordinate boundaries (-90 to 90 lat, -180 to 180 lon), normalizes timestamps to UTC, and standardizes units (`knots` for wind speed, `mb` for central pressure).
3. **Sync** the cleaned data to the backend:
   ```bash
   # Dry run: validates and reports, no database writes
   python src/preprocessing/sync_to_backend.py --dry-run

   # Real sync: requires the backend's internal import token
   export VORTICAST_INTERNAL_IMPORT_TOKEN=<your-token>
   python src/preprocessing/sync_to_backend.py
   ```
   The sync sends batches to `POST /api/v1/internal/ingestion/storms` (options: `--csv`, `--meta`, `--api-url`, `--batch-storms`). Ingestion is disabled until `VORTICAST_INTERNAL_IMPORT_TOKEN` is set on the backend.

The backend detects and skips duplicate observations and records each run in the ingestion log (`GET /api/v1/internal/ingestion/runs`).

---

## 6. Training & Evaluating Models

### Baseline Track & Intensity Models
```bash
cd ml
python src/training/train_v2.py --dataset data/processed/ibtracs_last3years_clean.csv --horizon-hours 24
```
This script:
- Performs a **storm-aware chronological split** (train storms vs test storms) to prevent data leakage.
- Trains `BaselineMLTrackModel` and `BaselineMLIntensityModel` using Ridge regression on motion velocity and intensity change features.
- Saves `.joblib` artifacts to `ml/saved_models/` (default `--models-dir`).

Evaluate on held-out data:
```bash
python src/evaluation/run_evaluation.py --dataset data/processed/ibtracs_last3years_clean.csv
```
This writes a JSON report to `ml/evaluation_reports/` and compares track displacement errors (km) and intensity MAE/RMSE against constant-motion and persistence benchmarks.

### Satellite Classifier (EfficientNetB0) — Experimental
- Training entry point: `ml/scripts/train_efficientnet_b0.py`, configured by `ml/configs/efficientnet_b0.json`.
- The classifier predicts one of `T1.5` to `T8` from PNG or JPEG satellite images.
- **Status: experimental.** On the held-out test split, the current checkpoints reach roughly 0.37–0.42 accuracy and 0.30–0.37 macro-F1. The T1.5 and T8 classes have very few training images, and the expanded dataset (`ml/datasets/expanded_v1/`) has no independently verified images yet. Treat outputs as unvalidated.
- The ML service loads the checkpoint at the path set by `SATELLITE_MODEL_PATH`. Without it, the service reports `SATELLITE_MODEL_NOT_TRAINED` (503). `docker-compose.yml` currently points at `ml/saved_models/efficientnet_b0_finetuned/efficientnet_b0_best.pt`.

### Model Artifacts Are Not in Git
Trained `.joblib` and `.pt` files are excluded by `.gitignore`. A fresh clone has no models, so forecast and satellite endpoints will return unavailable errors until the artifacts are copied into `ml/saved_models/` or retrained.

---

## 7. Generating Predictions & Explaining Changes

### Generate an Experimental Forecast:
```bash
curl -X POST "http://localhost:8000/api/v1/predictions" \
  -H "Content-Type: application/json" \
  -d '{"storm_id": 1, "forecast_horizon_hours": 24}'
```
Response:
```json
{
  "id": 1,
  "storm_id": 1,
  "issued_at_utc": "2023-10-25T06:00:00Z",
  "valid_at_utc": "2023-10-26T06:00:00Z",
  "forecast_horizon_hours": 24,
  "predicted_latitude": 18.52,
  "predicted_longitude": -101.44,
  "predicted_wind_speed_kts": 82.3,
  "wind_speed_unit": "knots",
  "model_name": "BaselineRidgeTrackModel",
  "model_version": "1.0.0",
  "input_snapshot_id": "2023297N10087_obs11_202310250600",
  "status": "completed"
}
```

### Inspect Historical Forecast Versions:
```bash
curl "http://localhost:8000/api/v1/storms/1/predictions/history"
```

### Explain Why a Prediction Changed:
When an updated forecast is generated (e.g. prediction ID 2 after new observations are recorded), request the change explanation:
```bash
curl "http://localhost:8000/api/v1/predictions/2/changes"
```
Response:
```json
{
  "current_prediction_id": 2,
  "previous_prediction_id": 1,
  "prediction_changed": true,
  "track_shift_km": 42.15,
  "wind_speed_change_kts": -5.0,
  "variables_changed": ["track_position", "wind_speed"],
  "changed_inputs": [
    {
      "feature_name": "translation_speed_kmh",
      "previous_value": 24.5,
      "current_value": 28.2,
      "difference": 3.7,
      "description": "Feature 'translation_speed_kmh' shifted from 24.5 to 28.2 (delta: 3.7)."
    }
  ],
  "explanation_method": "RULE_BASED_METRIC_DIFFERENCING_AND_PROVENANCE",
  "evidence": [
    {
      "metric": "track_shift",
      "description": "Predicted center shifted by 42.15 km over 24h horizon.",
      "raw_data": {
        "previous_coords": [18.52, -101.44],
        "current_coords": [18.81, -101.72],
        "shift_km": 42.15
      }
    }
  ],
  "limitations": [
    "Quantified track and intensity shifts represent measured differences between forecast runs, NOT proven physical causation.",
    "Atmospheric environmental drivers (sea surface temperature, vertical wind shear) are not causally attributed unless explicitly modeled.",
    "If model versions or input observation intervals changed, shifts reflect combined effects of new inputs and algorithmic updates."
  ]
}
```

---

## 8. Automated Testing & Code Quality

### Java Backend
```bash
cd backend-java
mvn test
```

### ML Inference Service
```bash
cd ml-service
pytest tests/ -v
```

### ML Research Environment
```bash
cd ml
pytest tests/ -v
```

### Frontend Type-Checking & Production Build
```bash
cd frontend
npm run build      # runs tsc, then vite build
```

Test counts change as the suites grow, so check each run's output rather than this README.

---

## 9. Feature Availability Matrix

| Feature | Out-of-the-Box (Immediate) | Requires Imported Dataset | Requires Trained Model |
| :--- | :---: | :---: | :---: |
| **API Root & Documentation** (`/`, `/docs`) |  Yes | No | No |
| **System Health Check** (`/api/v1/health`) |  Yes | No | No |
| **Public Storm & Observation Queries** |  Yes (empty if no data) | Yes | No |
| **Storm Track Analytics** |  Yes (empty if no data) | Yes | No |
| **Dataset Ingestion** (internal, token-protected) |  No (token required) | Yes (cleaned CSV) | No |
| **Model Training & Evaluation** |  No | Yes (>= 24h tracks) | No |
| **Forecast Generation** (`POST /predictions`) |  No | Yes (>= 2 observations) | Yes |
| **Prediction Change Explanations** |  No | Yes | Yes (>= 2 forecast runs) |
| **Satellite Classification** (experimental, admin) |  No | Yes (uploaded images) | Yes (EfficientNetB0 checkpoint) |

---

## 10. Troubleshooting

- **Error: `MODEL_NOT_AVAILABLE` (503 Service Unavailable)**:
  Verify `ml-service/` is running and `MODEL_ARTIFACTS_DIR` points to `ml/saved_models/` containing the `.joblib` model artifacts. See Section 6.
- **Error: `SATELLITE_MODEL_NOT_TRAINED` (503 Service Unavailable)**:
  Set `SATELLITE_MODEL_PATH` for the ML service to a valid EfficientNetB0 checkpoint. The default path inside the container does not exist unless you provide it.
- **Error: `IMPORT_DISABLED` (503) or `UNAUTHORIZED` (401) on ingestion**:
  Set `VORTICAST_INTERNAL_IMPORT_TOKEN` on the backend and send the same value in the `X-Internal-Token` header (the sync script does this for you).
- **Error: `InsufficientObservationsException` (400 Bad Request)**:
  A storm must have at least 2 chronological observations in PostgreSQL to extract movement dynamics and speed.
- **PostgreSQL Connection Error**:
  Verify the `db` service is running (`docker compose up -d db`) and `POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_DB`, `POSTGRES_USER`, and `POSTGRES_PASSWORD` are configured in `backend-java/.env`.
