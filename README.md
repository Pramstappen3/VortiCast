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
- **Historical Cyclone Ingestion:** Robust CSV parsing supporting NOAA IBTrACS formats, schema validation, coordinate sanity checks, and duplicate handling.
- **Track & Intensity Analytics:** Cumulative track distance, translation speed, forward bearings, intensity trends, and duration statistics.
- **Experimental ML Forecasting:** XGBoost models (v3.2.0) that combine a storm's past track with the weather forecasts of NOAA (GFS) and ECMWF (AIFS and IFS). Two earlier Ridge regression versions (v1.0.0 and v2.0.0) can still be selected.
- **Immutable Forecast Versioning:** Every prediction is versioned with issuance timestamps, forecast horizon, and input observation snapshot provenance.
- **Explainable Forecast Differences:** Quantifies track shifts (in kilometers via great-circle geodesic calculation), wind speed differences, changed input features, and version updates between successive forecast runs, coupled with honest scientific limitations to prevent unsupported causal claims.
- **Experimental Satellite Classification:** T-number classification of the live feed's NASA images (ConvNeXt-Tiny) and of uploaded satellite images (EfficientNetB0), with admin-only upload and analysis history. Not validated for operational use (see Section 6).
- **Admin-Only Management:** Administrators sign in to manage cyclones and satellite imagery. Public users can view data without signing in.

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
   The backend loads this file when started from `backend-java/`. Write values without quotes; real environment variables take precedence.
2. Start PostgreSQL 16 from the repository root (`docker compose up -d db`). Flyway applies migrations V1–V9 on startup.
3. Run the test suite (uses in-memory H2, so PostgreSQL is not needed):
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
   uvicorn app.main:app --host 0.0.0.0 --port 8001 --env-file .env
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
Optional values in the root `.env`:
- `VORTICAST_AUTH_ADMIN_USERNAME` and `VORTICAST_AUTH_ADMIN_PASSWORD` create the first administrator on startup.
- `VORTICAST_INTERNAL_IMPORT_TOKEN` enables ingestion.
- `GROQ_API_KEY` lets the **Ask VortiCast** chat write its answers with a language model on [Groq](https://console.groq.com). The backend looks up the storms and forecasts itself (`POST /api/v1/chat`) and sends them with the question, so the key never reaches the browser. Without a key, or when Groq does not answer, the chat shows the stored facts. Chats are not stored by VortiCast.

The compose file starts PostgreSQL, the ML service, the Java backend, and the frontend. It mounts `ml/saved_models/` read-only into the ML service. Uploaded satellite images are kept in the `satellite_uploads` volume, which `docker compose down -v` deletes.

### Local development
Start the Java backend (port 8000):
```bash
cd backend-java
mvn spring-boot:run
```
Start the ML service (port 8001) in a separate terminal, from `ml-service/`:
```bash
uvicorn app.main:app --host 0.0.0.0 --port 8001 --env-file .env
```
Start the frontend dev server (port 5173), from `frontend/`:
```bash
npm run dev
```

Once running:
- **Backend health**: [http://localhost:8000/api/v1/health](http://localhost:8000/api/v1/health)
- **ML service health**: [http://localhost:8001/ml/v1/health](http://localhost:8001/ml/v1/health)
- **ML service API docs**: [http://localhost:8001/docs](http://localhost:8001/docs)
- **Dashboard**: [http://localhost:5173/](http://localhost:5173/)

---

## 5. Dataset Ingestion

VortiCast ingests historical best-track data from **NOAA IBTrACS** ([NOAA NCEI IBTrACS Archive](https://www.ncei.noaa.gov/products/international-best-track-archive)). The pipeline has three stages, all run from `ml/`:

1. **Acquire** the raw IBTrACS file:
   ```bash
   python src/preprocessing/ibtracs_acquisition.py
   ```
2. **Clean** it into a processed CSV. This drops rows with invalid coordinates and duplicate storm/time pairs, normalizes timestamps to UTC, and blanks out impossible wind and pressure values. Blank official (WMO) readings are filled from the US agency's reading when IBTrACS marks it as an original report; the interpolated 3-hourly values are not used, because they contain later data. `WIND_SOURCE` records where each wind came from:
   ```bash
   python src/preprocessing/ibtracs_cleaner.py \
     --input data/raw/ibtracs.last3years.list.v04r01.csv \
     --output data/processed/ibtracs_last3years_clean.csv
   ```
3. **Sync** the cleaned data to the backend:
   ```bash
   # Dry run: no database writes
   python src/preprocessing/sync_to_backend.py --dry-run

   # Real sync: requires the backend's internal import token
   export VORTICAST_INTERNAL_IMPORT_TOKEN=<your-token>
   python src/preprocessing/sync_to_backend.py
   ```

The sync sends batches to `POST /api/v1/internal/ingestion/storms`. Ingestion is disabled until `VORTICAST_INTERNAL_IMPORT_TOKEN` is set on the backend. Re-running it does not duplicate observations: existing ones are matched by timestamp and source. Past runs are listed at `GET /api/v1/internal/ingestion/runs`.

The raw and processed CSVs under `ml/data/` are not in git, so a fresh clone must run steps 1 and 2 first.

### Ocean data
The Env Analytics page shows the sea surface temperature (NOAA OISST v2.1) and ocean heat (NOAA AOML TCHP) under each storm. The forecast models do not use them. To load them for the stored storms:
```bash
docker exec vorticast-postgres sh -c 'psql -tA -F, -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "select s.id, s.external_id, extract(epoch from o.timestamp_utc)::bigint, o.latitude, o.longitude from observations o join storms s on s.id = o.storm_id order by o.timestamp_utc"' > track_points.csv
cd ml
python -m src.preprocessing.load_ocean_data fetch sst ../track_points.csv ocean_work    # about 10 minutes
python -m src.preprocessing.load_ocean_data fetch tchp ../track_points.csv ocean_work   # about 20 minutes
python -m src.preprocessing.load_ocean_data load ../track_points.csv ocean_work         # needs VORTICAST_INTERNAL_IMPORT_TOKEN
```
Each position gets the newest daily value from before its time. When the data was loaded in December 2026, NOAA's ocean heat data ended on 9 September 2026, so later storms have none. The live feed adds the sea temperature of new storms by itself (section 6). Ocean heat is only loaded with these steps.

---

## 6. Training & Evaluating Models

### Track & Intensity Models
The ML service serves v3.2.0 unless `VORTICAST_MODEL_VERSION` is set to `3.1.0`, `2.0.0` or `1.0.0`. Its track and wind forecasts are those of v3.1.0; only the strengthen/hold/weaken label is new. Mean errors of 24-hour forecasts on the same 124 held-out storms (3 October 2025 to 20 November 2026):

| Model | Track | Wind |
| :--- | ---: | ---: |
| Keep moving the same way / no change of wind | 198 km | 12.7 kt |
| v2.0.0 (Ridge, as served) | 181 km | 11.3 kt |
| v3.1.0 without weather models | 166 km | 9.3 kt |
| GFS alone (NOAA) | 98 km | - |
| IFS alone (ECMWF) | 92 km | - |
| v3.1.0 with GFS only | 86 km | 7.7 kt |
| AIFS alone (ECMWF) | 79 km | - |
| **v3.1.0 and v3.2.0 (default)** | **69 km** | **7.3 kt** |

**How it works.** XGBoost models learn from the storm's last 24 hours (IBTrACS, 4,000+ storms since 1980), from winds, pressure and humidity around it in NOAA's [GFS](https://registry.opendata.aws/noaa-gfs-bdp-pds/) (473 storms since March 2021), and from how [ECMWF's open forecasts](https://www.ecmwf.int/en/forecasts/datasets/open-data) AIFS and IFS move the storm (191 storms since January 2024, CC BY 4.0). Most of the skill comes from these weather models: v3.1.0 combines and corrects them. A forecast only uses runs that were already published at that time.

**Without some of the data.** The ML service downloads the weather data for each forecast, which takes a few seconds. The model name on the page says what was used: `MultiWeather`, `GfsCorrected` (storms before 2024, or ECMWF not reachable) or `HistoryOnly` (before March 2021, or no internet).

**Strengthen, hold or weaken.** The label says whether the wind changes by 10 knots or more in 24 hours. Its own classifier also reads the hurricane models (SHIPS, LGEM, HWRF, HAFS, CHIPS and others) in [NCAR's public archive](https://hurricanes.ral.ucar.edu/repository/). When its chance is below 71%, the page says "Not sure", with the most likely label and the reasons. On 3,195 held-out forecasts:

| Label | Share of forecasts | Exactly right | Macro F1 |
| :--- | ---: | ---: | ---: |
| v3.1.0, all | 100% | 72% | 0.73 |
| v3.2.0, all | 100% | 73% | 0.73 |
| **v3.2.0, when it is sure** | **63%** | **83%** | **0.84** |
| **v3.2.0, high confidence (chance of 82% or more)** | **44%** | **88%** | **0.88** |
| v3.2.0, when it is not sure | 37% | 56% | 0.54 |

Always quote the 0.84 and the 0.88 together with their shares. The hurricane models were also tried for the wind forecast, but missed the pass mark, so they are not used there.

**Error ranges.** Each forecast has its own 70% range for position and wind. On the held-out storms they contained 68% of the positions and 70% of the winds.

Rules set beforehand and full results: `ml/evaluation_reports/forecast_v3/`. The test storms were scored three times: with GFS only, with all weather models, and with the hurricane models. To train and test:
```bash
cd ml
CSV=data/processed/ibtracs_since1980_clean.csv; GFS=datasets/processed/gfs_storms; EC=datasets/processed/ecmwf_storms
python -m src.preprocessing.ibtracs_cleaner --input data/raw/ibtracs.since1980.list.v04r01.csv --output $CSV
python -m src.training.forecast_v3.download_gfs $CSV $GFS      # 2 GB, 20 minutes
python -m src.training.forecast_v3.download_ecmwf $CSV $EC     # 15 minutes
python -m src.training.forecast_v3.download_gfs $CSV $GFS --off-hours --from 2025-10-03
python -m src.training.forecast_v3.download_ecmwf $CSV $EC --off-hours --from 2025-10-03
python -m src.training.forecast_v3.train $CSV $GFS saved_models/forecast_v3.joblib
python -m src.training.forecast_v3.train_final $CSV $GFS $EC saved_models/forecast_v3.joblib saved_models/forecast_v3_1.joblib
python -m src.evaluation.forecast_v31_test $CSV $GFS $EC saved_models/forecast_v3_1.joblib saved_models evaluation_reports/forecast_v3/test_v31.json 7
RAW=data/raw/ibtracs.since1980.list.v04r01.csv; AD=datasets/processed/adeck_storms
python -m src.preprocessing.adeck_collector $AD                # 10 minutes
python -m src.training.forecast_v3.train_expert $CSV $RAW $GFS $EC $AD saved_models/forecast_v3_1.joblib saved_models/forecast_v3_2.joblib evaluation_reports/forecast_v3/training_expert.json
python -m src.evaluation.forecast_v32_test $CSV $RAW $GFS $EC $AD saved_models/forecast_v3_2.joblib evaluation_reports/forecast_v3/test_v32.json
```
After training, update the SHA-256 value of the version in `ml-service/app/core/config.py`.

#### Earlier versions
Measured on the same 124 storms:

| Version | Mean track error | Wind MAE |
| :--- | ---: | ---: |
| v1.0.0 | 353.93 km | 39.46 kt |
| v2.0.0 | 180.68 km | 12.78 kt |
| v2.0.0 as served, with gaps filled | 180.6 km | 11.41 kt |

IBTrACS often has no wind or pressure on every second row. When serving forecasts, the ML service fills gaps in the last two rows from readings within 24 hours (`ml-service/app/ml/gap_filling.py`). The training and evaluation scripts do not, so they reproduce the first two rows. When the latest wind is missing, gap filling cuts wind MAE from 24.0 to 10.8 kt (73 held-out samples).

These rows were measured on data cleaned before US readings were recovered, and v2.0.0 was trained on that data. With recovered readings as input, the same v2.0.0 model has a wind MAE of 11.42 kt against official winds (1,286 samples). Against recovered winds it is 11.19 kt, down from 25.92 kt (1,817 samples). Track error is 181.0 km on the same forecasts. A retrained model was not clearly better (-0.12 kt, 95% range -0.25 to +0.03), so v2.0.0 was kept. Rerunning the training or evaluation scripts on newly cleaned data will give different numbers from this table.

### Strengthen/Hold/Weaken Label — Experimental
The label on the forecast panel compares the 24-hour wind forecast with the current wind. It needs no model of its own. With v3, a forecast change of 7 kt or more gives "Strengthen" or "Weaken". On 3,195 forecasts of the held-out storms it was right 72% of the time (macro F1 0.73) and pointed the wrong way in 1.1%.

The rest of this section is about v2, where a forecast change of 6 kt or more gave "Strengthen" or "Weaken", a cut-off chosen on the validation storms. The label counts as right when the wind really changed by at least 10 kt that way, or by less than 10 kt for "Hold".

On 3,137 forecasts from 122 held-out storms:

| Method | Accuracy | Macro F1 | Wrong way |
|---|---|---|---|
| Label | 52.2% | 0.527 | 3.9% |
| "The last 24 hours will repeat" | 52.0% | 0.492 | 9.0% |
| "Always hold" | 45.8% | 0.210 | 0% |

"Strengthen" was right 43% of the time, "Hold" 52% and "Weaken" 68%. The label narrowly missed the pass mark set before the test: its macro F1 gain over "the last 24 hours will repeat" has a 95% range of -0.002 to +0.073, which includes zero. Reproduce this with `python ml/src/evaluation/intensity_trend.py --test`; the full results are in `ml/evaluation_reports/intensity_trend/report.json`.

> **24-hour forecasts only.** All versions ignore the requested horizon, so the API rejects anything other than 24 with `UNSUPPORTED_FORECAST_HORIZON` (400) until a model is trained for other horizons.

Train v2 (this overwrites the v2 files in `ml/saved_models/`):
```bash
cd ml
python src/training/train_v2.py
```
It splits storms chronologically so no storm appears in both training and test data, then tunes and fits scaled Ridge models for track and intensity.

> **After retraining**, update the v2 SHA-256 values in `ml-service/app/core/config.py`. The ML service rejects any artifact whose checksum does not match.

Evaluate on held-out data:
```bash
# v1.0.0
python src/evaluation/run_evaluation.py --dataset data/processed/ibtracs_last3years_clean.csv

# v1.0.0 against v2.0.0
python src/evaluation/compare_v1_v2.py
```
Reports are written to `ml/evaluation_reports/`.

### Satellite Classifier (EfficientNetB0) — Experimental
- Training entry point: `ml/scripts/train_efficientnet_b0.py`, configured by `ml/configs/efficientnet_b0.json`. See `ml/README.md` for how to run it.
- The classifier predicts one of `T1.5` to `T8` from PNG or JPEG satellite images.
- **Status: experimental.** The app averages three EfficientNetB0 models. On the held-out test split (177 images) they reach 0.46 accuracy, 0.87 within one class and 0.41 macro-F1, against 0.42, 0.85 and 0.37 for the earlier single model. That gain is small enough to be partly luck: it missed the improvement target set before testing (see `ml/README.md`). The T1.5 and T8 classes have very few training images, and the expanded dataset (`ml/datasets/expanded_v1/`) has no independently verified images yet. Treat outputs as unvalidated.
- The ML service loads the checkpoint set by `SATELLITE_MODEL_PATH`, or averages several separated by commas. Without it, the service reports `SATELLITE_MODEL_NOT_TRAINED` (503). `docker-compose.yml` uses the three files in `ml/saved_models/efficientnet_b0_ensemble/`. To go back to the single model, set `SATELLITE_MODEL_PATH=/app/saved_models/efficientnet_b0_finetuned/efficientnet_b0_best.pt` in the root `.env` and run `docker compose up -d ml-service`.

### Satellite Classifier for Live Images (ConvNeXt-Tiny, XGBoost and ADT) — Experimental
The live feed's NASA images look different from the photos above, so they have their own model. Two ConvNeXt-Tiny networks look at the colour image and the infrared image (cloud-top temperature) of the same satellite pass and estimate the wind. An XGBoost model then combines their estimate with those of the storm's passes in the last 72 hours and with the University of Wisconsin's [ADT](https://tropic.ssec.wisc.edu/real-time/adt/) estimates, which are made automatically from geostationary images about every half hour. The T-number follows from the resulting wind. So the result is not only our own networks' work: it includes an outside product. The training used 14,096 NASA GIBS image pairs from 2002 to October 2025, with the wind taken from IBTrACS. On 3,714 images of 123 later storms:

| On the same images | Exactly right | Within one class | Macro F1 | Precision | Recall |
| :--- | ---: | ---: | ---: | ---: | ---: |
| Model for uploaded photos | 33% | 79% | 0.29 | - | - |
| Colour only | 54% | 91% | 0.48 | 0.45 | 0.53 |
| Colour and infrared, one pass | 59% | 97% | 0.59 | 0.59 | 0.61 |
| Colour and infrared, average with earlier passes (v3.1.0) | 64% | 97% | 0.64 | 0.65 | 0.64 |
| **The same with XGBoost and ADT (v4.0.0, default)** | **63%** | **97%** | **0.64** | **0.67** | **0.65** |

The last step does not change the class score, and the weakest class (T1.5) got worse (F1 0.65 to 0.50). It lowers the mean wind error from 5.9 to 4.9 kt (95% interval of the change -1.3 to -0.7). 70% of the test images had an ADT estimate; without one the model uses only the passes.

These numbers cannot be compared with the 0.41 above, because the images are different.

**Strength groups.** The same estimated wind also gives one of four groups, which the page shows first: below storm strength (under 34 kt), storm (34 to 63), hurricane (64 to 95) and major hurricane (96 or more). On the same 3,714 images the group is exactly right for 83%, with macro F1 0.84 (95% interval 0.82 to 0.86). It was 79% and 0.80 without ADT. Groups with a stated chance of 75% or more are marked **high confidence**: 71% of the images, 92% right, macro F1 0.92 (95% interval 0.90 to 0.94). The other 29% are right 63% of the time. Four groups are an easier task than eight classes, so do not compare this with the table above.

The test storms were scored six times for live models: once for each of the last four rows, once for a model that also read night images, and once for a model that also read 3-hourly geostationary images. The night model missed its pass mark. The other gained too little to be worth its downloads (groups 0.842 against 0.840), so neither is used. The ML service loads the checkpoints in `SATELLITE_INFRARED_MODEL_PATH` and the XGBoost model in `SATELLITE_SERIES_MODEL_PATH`. Leave the second one empty to go back to the average. When an image has no infrared partner it uses the colour-only ones in `SATELLITE_LIVE_MODEL_PATH`, and without those the photo model. Rules and results: `ml/evaluation_reports/satellite_live/`.

### Live Satellite Feed — Experimental
The `live-feed` container (`ml/src/live/satellite_feed.py`) looks for new data every 30 minutes:
1. It updates storm positions from the IBTrACS list of active storms.
2. For storms with a position in the last 5 days, it requests a new 24-hour forecast when the newest position has a measured wind and no forecast yet.
3. For the same storms, it adds the sea surface temperature (NOAA OISST) to positions that have none. NOAA publishes each day about two days later, as a preliminary value.
4. It downloads new daytime colour images from NOAA-20, NOAA-21, Suomi NPP, Aqua and Terra (NASA GIBS), centred on the storm.
5. It adds the infrared image of the same pass when NASA has it, and sends them to `POST /api/v1/internal/ingestion/satellite-images`, which stores each image once and runs the satellite classifier on it. The Overview page shows the results.

Each satellite passes over a storm about once a day in daylight, so expect up to five new images a day. IBTrACS positions can be days old, and an image is only used within 6 hours of a known position. The 10-minute infrared images on the map (GOES and Himawari) are for viewing only, because the model was not trained on them.

`LIVE_FEED_INTERVAL_MINUTES` and `LIVE_FEED_MAX_AGE_DAYS` in the root `.env` change the timing. To show the feed on a stored storm:
```bash
docker exec vorticast-live-feed python -m src.live.satellite_feed --replay <external-id>
```

### Model Artifacts Are Not in Git
Trained `.joblib` and `.pt` files are excluded by `.gitignore`. A fresh clone has no models, so forecast and satellite endpoints will return unavailable errors until the artifacts are in place. Copy the whole `ml/saved_models/` folder from a machine that has it. The files must be byte-identical, because the ML service verifies the baseline models by SHA-256.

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
  "model_version": "2.0.0",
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
python -m pytest tests/ -v
```

### ML Research Environment
```bash
cd ml
python -m pytest tests/ -v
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
| **ML Service API Documentation** (port 8001, `/docs`) |  Yes | No | No |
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
  Verify `MODEL_ARTIFACTS_DIR` points to `ml/saved_models/` containing the `.joblib` model artifacts. This error also appears when a file's SHA-256 does not match `ml-service/app/core/config.py`. See Section 6.
- **Error: `SATELLITE_MODEL_NOT_TRAINED` (503 Service Unavailable)**:
  Set `SATELLITE_MODEL_PATH` for the ML service to a valid EfficientNetB0 checkpoint. It must be a real environment variable, so start `uvicorn` with `--env-file .env` if you keep it in `ml-service/.env`.
- **Error: `IMPORT_DISABLED` (503) or `UNAUTHORIZED` (401) on ingestion**:
  Set `VORTICAST_INTERNAL_IMPORT_TOKEN` on the backend and send the same value in the `X-Internal-Token` header (the sync script does this for you).
- **Error: `InsufficientObservationsException` (400 Bad Request)**:
  A storm must have at least 2 chronological observations in PostgreSQL to extract movement dynamics and speed.
- **PostgreSQL Connection Error**:
  Verify the `db` service is running (`docker compose up -d db`) and `POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_DB`, `POSTGRES_USER`, and `POSTGRES_PASSWORD` are set in `backend-java/.env`, and that you started the backend from `backend-java/`.
