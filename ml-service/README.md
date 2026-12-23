# VortiCast Standalone ML Service

Stateless Python + FastAPI microservice for tropical cyclone track and intensity inference, environmental feature extraction, and experimental satellite image classification.

## Running Locally

```bash
cd ml-service
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt
cp .env.example .env
.venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8001 --env-file .env --reload
```

### Model Configuration
- `MODEL_ARTIFACTS_DIR` defaults to `../ml/saved_models`. Model files are not in git, so copy that folder from a machine that has it.
- `VORTICAST_MODEL_VERSION` selects the baseline models: `2.0.0` (default) or `1.0.0`. Both only forecast 24 hours ahead. The files must match the SHA-256 values in `app/core/config.py`.
- `SATELLITE_MODEL_PATH` points to the EfficientNetB0 checkpoint, or to several separated by commas, whose probabilities are averaged. It is not in `.env.example`; to use the same checkpoints as Docker Compose, add this to `.env`:
  ```bash
  SATELLITE_MODEL_PATH=../ml/saved_models/efficientnet_b0_ensemble/seed_42.pt,../ml/saved_models/efficientnet_b0_ensemble/seed_43.pt,../ml/saved_models/efficientnet_b0_ensemble/seed_44.pt
  ```
  This one is read directly from the process environment, which is why the command above passes `--env-file .env`.

### Running Tests

```bash
# from ml-service/
.venv/bin/python -m pytest tests/ -v
```

---

## Java Spring Boot Integration Contract (`http://localhost:8001/ml/v1`)

### 1. `GET /ml/v1/health`
Checks service readiness and model artifact availability.

**Response (`200 OK`):**
```json
{
  "status": "ok",
  "service": "VortiCast ML Service",
  "version": "1.0.0",
  "configured_model_version": "2.0.0",
  "track_model_available": true,
  "intensity_model_available": true,
  "track_model_version": "2.0.0",
  "intensity_model_version": "2.0.0"
}
```
*(Returns `"status": "degraded"` if either baseline model is missing or fails verification. The satellite model is not covered by this check.)*

---

### 2. `POST /ml/v1/predict`
Runs feature extraction and ML inference on chronological storm observations.

**Request Body:**
```json
{
  "observations": [
    {
      "timestamp_utc": "2023-10-24T06:00:00Z",
      "latitude": 15.2,
      "longitude": -98.4,
      "wind_speed_kts": 65.0,
      "central_pressure_mb": 985.0
    },
    {
      "timestamp_utc": "2023-10-24T12:00:00Z",
      "latitude": 15.8,
      "longitude": -99.1,
      "wind_speed_kts": 75.0,
      "central_pressure_mb": 978.0
    }
  ],
  "forecast_horizon_hours": 24
}
```
- `observations`: Required, array of at least **2** chronological observations.
  - `timestamp_utc` (ISO-8601 UTC datetime, required)
  - `latitude` (float, `-90.0` to `90.0`, required)
  - `longitude` (float, `-180.0` to `180.0`, required)
  - `wind_speed_kts` (float `>= 0`, optional)
  - `central_pressure_mb` (float `> 0`, optional)
- `forecast_horizon_hours`: Only `24` is supported (default `24`); other values return `422`.

**Response (`200 OK`):**
```json
{
  "predicted_latitude": 16.95,
  "predicted_longitude": -100.42,
  "predicted_wind_speed_kts": 82.3,
  "wind_speed_unit": "knots",
  "forecast_horizon_hours": 24,
  "track_model_name": "BaselineRidgeTrackModel",
  "track_model_version": "2.0.0",
  "intensity_model_name": "BaselineRidgeIntensityModel",
  "intensity_model_version": "2.0.0",
  "features_snapshot": {
    "curr_lat": 15.8,
    "curr_lon": -99.1
  },
  "factor_contributions": {
    "current_wind": { "wind_kts": 70.1, "latitude_deg": 0.02, "longitude_deg": -0.01 }
  },
  "imputed_inputs": []
}
```

`factor_contributions` has one entry per factor (shortened here); each column adds up to the model's prediction. See `docs/prediction_explanations.md`.

**Error Responses:**
- `422 Unprocessable Entity`: Invalid coordinates, fewer than 2 observations, or invalid schema.
- `503 Service Unavailable`: Model artifact missing or incompatible (`{"detail": {"error": "MODEL_NOT_AVAILABLE", ...}}`).

---

### 3. `POST /ml/v1/features/environmental`
Builds structured environmental features from storm observations and their linked environmental data. See `app/schemas/environmental_feature_request.py` and `environmental_feature_response.py` for the full contract.

---

### 4. `POST /ml/v1/satellite/classify` (experimental)
Estimates a T-number (`T1.5` to `T8`) from a PNG or JPEG image. The model is not validated for operational use.

**Request Body:**
```json
{
  "image_base64": "<base64-encoded PNG or JPEG>",
  "filename": "upload.png"
}
```

**Response (`200 OK`):**
```json
{
  "predicted_t_number": "T4",
  "confidence_score": 0.61,
  "model_name": "efficientnet_b0",
  "model_version": "1.1.0-ensemble"
}
```

**Error Responses:**
- `422 Unprocessable Entity`: Not a valid base64 PNG or JPEG (`INVALID_IMAGE`).
- `503 Service Unavailable`: Checkpoint missing or unloadable (`SATELLITE_MODEL_NOT_TRAINED`).

---

**Timeout & Resilience Recommendations (Spring Boot):**
- Configure connect timeout `<= 2s` and read timeout `<= 5s`.
- Map `503` or connection refused from `ml-service` to `MlServiceUnavailableException` (`503`) in Spring Boot.

