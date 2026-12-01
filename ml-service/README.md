# VortiCast Standalone ML Service

Stateless Python + FastAPI microservice for tropical cyclone track and intensity inference.

## Running Locally

```bash
cd ml-service
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt
cp .env.example .env
.venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8001 --reload
```

> **Note:** `MODEL_ARTIFACTS_DIR` defaults to `../ml/saved_models` where trained `.joblib` artifacts exist.

### Running Tests

```bash
ml-service/.venv/bin/python -m pytest ml-service/tests/ -v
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
  "track_model_available": true,
  "intensity_model_available": true,
  "track_model_version": "1.0.0",
  "intensity_model_version": "1.0.0",
  "artifacts_dir": "/path/to/saved_models"
}
```
*(Returns `"status": "degraded"` if either model artifact is missing.)*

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
- `forecast_horizon_hours`: Integer (`1` to `120`, default `24`).

**Response (`200 OK`):**
```json
{
  "predicted_latitude": 16.95,
  "predicted_longitude": -100.42,
  "predicted_wind_speed_kts": 82.3,
  "wind_speed_unit": "knots",
  "forecast_horizon_hours": 24,
  "track_model_name": "BaselineRidgeTrackModel",
  "track_model_version": "1.0.0",
  "intensity_model_name": "BaselineRidgeIntensityModel",
  "intensity_model_version": "1.0.0",
  "features_snapshot": {
    "curr_lat": 15.8,
    "curr_lon": -99.1
  }
}
```

**Error Responses:**
- `422 Unprocessable Entity`: Invalid coordinates, fewer than 2 observations, or invalid schema.
- `503 Service Unavailable`: Model artifact missing or incompatible (`{"detail": {"error": "MODEL_NOT_AVAILABLE", ...}}`).

**Timeout & Resilience Recommendations (Spring Boot):**
- Configure connect timeout `<= 2s` and read timeout `<= 5s`.
- Map `503` or connection refused from `ml-service` to `MlServiceUnavailableException` (`503`) in Spring Boot.

