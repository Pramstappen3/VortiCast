# VortiCast Phase 9.3.5: Environmental Feature Engineering

**Status:** Implemented & Verified (Java 45/45 tests passing · `ml-service` 16/16 tests passing · `ml` 16/16 tests passing)

---

## 1. Architecture Overview

- **Java 21 + Spring Boot** (`backend-java/`): Owns API endpoints, `X-Internal-Token` authentication, storm/link retrieval, Python service coordination, validation, atomic feature persistence, and `REQUIRES_NEW` audit run tracking.
- **Python + FastAPI** (`ml-service/`): Owns scientific unit normalization, physical bounds validation, deterministic candidate link selection, missingness/completeness calculation, and independent historical-as-of enforcement (`POST /ml/v1/features/environmental`).
- **PostgreSQL 16** (`V7__storm_environmental_features.sql`): Persists `storm_environmental_feature_runs` and `storm_environmental_features` without duplicating raw `environmental_observations`.
- **Existing ML Models**: `ml-service/app/ml/features.py` (v1.0.0/v2.0.0) and all saved model artifacts remain completely untouched.

---

## 2. Feature Definitions & Units

| Feature Field | Type | Units | Description |
| :--- | :--- | :--- | :--- |
| `sst_c` | `DOUBLE PRECISION` (nullable) | `degC` | Sea Surface Temperature normalized to °C (`K - 273.15` when Kelvin); valid bounds `[-2.0, 42.0] °C` |
| `sst_available` | `BOOLEAN` | — | `true` iff a valid SST feature was extracted |
| `sst_quality` | `VARCHAR(32)` | — | `EXACT`, `INTERPOLATED`, `APPROXIMATE`, or `UNAVAILABLE` |
| `sst_spatial_method` | `VARCHAR(32)` | — | `EXACT_GRID`, `BILINEAR_INTERPOLATION`, `NEAREST_NEIGHBOR`, or `NONE` |
| `sst_temporal_method` | `VARCHAR(32)` | — | `EXACT_TIMESTAMP`, `NEAREST_TIMESTAMP`, or `NONE` |
| `sst_distance_km` | `DOUBLE PRECISION` (nullable) | `km` | Haversine distance from cyclone center to matched SST grid point |
| `sst_time_offset_hours` | `DOUBLE PRECISION` (nullable) | `hours` | Signed `env_valid_time_utc - storm_observation_time_utc` in hours |
| `tchp_kj_cm2` | `DOUBLE PRECISION` (nullable) | `kJ/cm2` | Tropical Cyclone Heat Potential; valid bounds `[0.0, 350.0] kJ/cm²` |
| `tchp_available` | `BOOLEAN` | — | `true` iff a valid TCHP feature was extracted |
| `tchp_quality` | `VARCHAR(32)` | — | `EXACT`, `INTERPOLATED`, `APPROXIMATE`, or `UNAVAILABLE` |
| `tchp_distance_km` | `DOUBLE PRECISION` (nullable) | `km` | Haversine distance to matched TCHP grid point |
| `tchp_time_offset_hours` | `DOUBLE PRECISION` (nullable) | `hours` | Signed temporal offset in hours |
| `feature_completeness` | `VARCHAR(32)` | — | `COMPLETE` (SST & TCHP), `PARTIAL` (one available), `UNAVAILABLE` (neither) |

---

## 3. Matching Quality & Missing-Data Behaviour

- Quality distinctions (`EXACT`, `INTERPOLATED`, `APPROXIMATE`, `UNAVAILABLE`) are preserved verbatim from `storm_environmental_links` and never promoted silently.
- When multiple links exist for the same `(storm_observation_id, dataset_type)`, Python selects by:
  1. Highest quality (`EXACT` > `INTERPOLATED` > `APPROXIMATE`),
  2. Smallest `abs(temporal_offset_hours)`,
  3. Earlier `env_valid_time_utc`,
  4. Smallest `spatial_distance_km`.
- **Missing data**: Unavailable or out-of-bounds/non-finite measurements remain `NULL` (`None` in Python, `null` in Java/PostgreSQL). Zero is never substituted.

---

## 4. Historical Data Leakage Protection

- `historical_as_of_mode` defaults to **`true`** in both Java (`EnvironmentalFeatureService`) and Python (`environmental_features.py`).
- **Defense in depth**:
  1. Java filters out any `StormEnvironmentalLink` with `env_valid_time_utc > storm_observation.timestamp_utc` before calling Python.
  2. Python independently rejects any link with `env_valid_time_utc > obs_time` or `temporal_offset_hours > 0`, even if spatially closer or `EXACT`, recording `future_observations_rejected`.
  3. `EnvironmentalFeaturePersistenceService` validates every returned feature and throws `IllegalArgumentException` (rolling back the persistence transaction and recording a `FAILED` audit run) if a future timestamp is ever returned when `historical_as_of_mode = true`.

---

## 5. Synthetic Data Isolation & Provenance

- `allow_synthetic` defaults to **`false`**.
- Java excludes `is_synthetic = true` links unless `allow_synthetic = true` is explicitly requested; Python independently raises `ValueError` (HTTP `422`) if a synthetic link is supplied when `allow_synthetic = false`.
- Public `GET /api/v1/storms/{stormId}/environmental-features` strictly filters `is_synthetic = false`.
- Every feature row records `sst_link_id`, `sst_dataset_id`, `sst_source_name`, `sst_source_version`, `tchp_link_id`, `tchp_dataset_id`, `tchp_source_name`, `tchp_source_version`, `feature_run_id`, and `provenance` (`JSONB`).

---

## 6. Database Schema (`V7__storm_environmental_features.sql`)

Created two tables via Flyway V7 (V1–V6 untouched):
- **`storm_environmental_feature_runs`**: Audit table recording `status` (`RUNNING`, `COMPLETED`, `FAILED`), counts, `error_summary`, and `metadata` JSONB (`Propagation.REQUIRES_NEW`).
- **`storm_environmental_features`**: Per-observation engineered features with `uq_storm_env_feat_obs_mode_synth UNIQUE (storm_observation_id, feature_version, historical_as_of_mode, is_synthetic)` for idempotent regeneration without duplicates.

---

## 7. API Contracts

| Endpoint | Auth | Description |
| :--- | :--- | :--- |
| `POST /api/v1/internal/storms/{stormId}/environmental-features/generate` | `X-Internal-Token` | Orchestrates link retrieval, Python extraction, validation, and transactional persistence |
| `GET /api/v1/internal/storms/{stormId}/environmental-features/runs` | `X-Internal-Token` | Paginated feature-generation audit runs |
| `GET /api/v1/storms/{stormId}/environmental-features` | Public | Paginated engineered features (`is_synthetic = false` enforced) |
| `POST /ml/v1/features/environmental` | Internal (`ml-service`) | Stateless Python extraction endpoint called by Java |

---

## 8. Test Coverage

- **Python `ml-service` (`backend/.venv/bin/python -m pytest ml-service/tests/ -v`)**: **16 passed** (5 new tests in [test_environmental_features.py](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml-service/tests/test_environmental_features.py) + 11 existing ML service tests).
- **Python `ml` (`ml/.venv/bin/python -m pytest tests/ -v`)**: **16 passed**.
- **Java Maven (`mvn test`)**: **45 tests run, 0 failures, 0 errors, 0 skipped** (including 3 end-to-end integration tests in [EnvironmentalFeatureTests.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/test/java/com/vorticast/EnvironmentalFeatureTests.java) covering `COMPLETE`/`PARTIAL`, `NULL` missingness, idempotency, `historical_as_of_mode`, transaction rollback + `FAILED` audit persistence, `X-Internal-Token` auth, and synthetic isolation).

---

## 9. Known Limitations

- Authentic NOAA OISST v2.1 / TCHP datasets are not yet ingested in the live database; verification used isolated synthetic test fixtures.
- Existing v1.0.0/v2.0.0 prediction models do not yet consume `storm_environmental_features` (reserved for a future model version).
- `backend-java` and `ml-service` Docker containers have not yet been rebuilt to deploy V7 and `/ml/v1/features/environmental`.
