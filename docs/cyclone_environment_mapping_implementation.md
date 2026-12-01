# VortiCast Phase 9.3.4B.2: Cyclone-to-Environment Mapping Implementation

**Status:** Implemented & Verified (Java 42/42 tests passing · Python ML 16/16 tests passing)  
**Design Reference:** [cyclone_environment_mapping_design.md](file:///home/pramstappen/Projects/VortiCast/VortiCast/docs/cyclone_environment_mapping_design.md)

---

## 1. Implemented Architecture

The storm-to-environment mapping system is implemented entirely in **Java 21 + Spring Boot**, backed by **PostgreSQL** (and H2 in-memory for unit/integration tests):
- **Flyway Migration**: [V6__storm_environmental_links.sql](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/resources/db/migration/V6__storm_environmental_links.sql)
- **Entity & Repositories**:
  - [StormEnvironmentalLink.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/entity/StormEnvironmentalLink.java)
  - [StormEnvironmentalLinkRepository.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/repository/StormEnvironmentalLinkRepository.java)
  - [EnvironmentalObservationRepository.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/repository/EnvironmentalObservationRepository.java) (windowed spatial+temporal candidate queries, including antimeridian wrap)
- **DTOs**:
  - [StormEnvironmentalMappingRequest.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/dto/request/StormEnvironmentalMappingRequest.java)
  - [StormEnvironmentalLinkResponse.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/dto/response/StormEnvironmentalLinkResponse.java)
  - [StormEnvironmentalMappingResultResponse.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/dto/response/StormEnvironmentalMappingResultResponse.java)
  - [StormEnvironmentalStatsResponse.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/dto/response/StormEnvironmentalStatsResponse.java)
- **Service & Controller**:
  - [StormEnvironmentalMappingService.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/service/StormEnvironmentalMappingService.java)
  - [StormEnvironmentalController.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/controller/StormEnvironmentalController.java)

Python ML models, training pipelines, legacy backend files, and Flyway V1–V5 migrations were not modified.

---

## 2. Database Schema (`V6__storm_environmental_links.sql`)

- **`storm_environmental_links`** table:
  - Foreign keys: `fk_sel_storm` (`storms(id)` `ON DELETE CASCADE`), `fk_sel_storm_obs` (`observations(id)` `ON DELETE CASCADE`), `fk_sel_dataset` (`environmental_datasets(id)` `ON DELETE CASCADE`), `fk_sel_env_obs` (nullable `environmental_observations(id)` `ON DELETE SET NULL`).
  - Unique constraint: `uq_storm_env_link_obs_dataset (storm_observation_id, dataset_id)`.
  - Stores `matched_value`, `units`, `spatial_method`, `temporal_method`, `match_quality`, `spatial_distance_km`, `temporal_offset_hours`, `temporal_offset_seconds`, `env_valid_time_utc`, `env_latitude`, `env_longitude`, `is_synthetic`, `historical_as_of_mode`, `mapping_algorithm_version`, `provenance` (`JSONB`), `calculated_at_utc`, `created_at_utc`, and `updated_at_utc`.
  - Indexes: `ix_sel_storm_id`, `ix_sel_storm_type_quality`, `ix_sel_env_obs_id`, `ix_sel_dataset_id`, `ix_sel_storm_synth`.
- **`environmental_observations`** supporting index:
  - `ix_env_obs_dataset_time_lat_lon (dataset_id, valid_time_utc, latitude, longitude)` for windowed bounding-box retrieval without duplicating grid rows.

---

## 3. Spatial & Temporal Algorithms

### Spatial Matching
1. **Exact Gridpoint (`EXACT_GRID`)**: Selected when nearest valid grid point has Haversine distance $\le \text{exact\_distance\_km}$ (default `1.5 km`).
2. **Bilinear Interpolation (`BILINEAR_INTERPOLATION`)**: When `prefer_interpolation = true` (default), locates the tightest 4 surrounding grid corners within `0.5°` cell span in a local longitude frame centered on the storm observation (ensuring $\pm 180^\circ$ antimeridian safety). Requires all 4 corners to be valid/finite; **never** interpolates across missing corners or substitutes zero.
3. **Nearest-Neighbour Fallback (`NEAREST_NEIGHBOR`)**: Falls back to the nearest valid grid point within `max_distance_km` (default `50.0 km`) via `GeospatialUtils.haversineDistanceKm`.
4. **Out-of-Range (`NONE` / `UNAVAILABLE`)**: Persists `matched_value = NULL`, `units = NULL`, `environmental_observation_id = NULL`.

### Temporal Matching & Historical/As-Of Mode
- **General Mode (`historical_as_of = false`, default)**: Matches nearest available timestamp within `±max_time_offset_hours` (default `±12.0 h`), breaking equidistant ties in favor of the **earlier** timestamp.
- **Historical/As-Of Mode (`historical_as_of = true`)**: Strictly excludes any environmental observation with `valid_time_utc > storm_observation.timestamp_utc` both in the SQL query upper bound (`queryEnd = maxTime`) and per-observation candidate filter (`candidateTime.isAfter(obsTime)`), preventing future-data leakage for historical ML feature generation.

---

## 4. Quality Flags

| Flag | Condition |
| :--- | :--- |
| `EXACT` | `EXACT_GRID` AND `EXACT_TIMESTAMP` |
| `INTERPOLATED` | `BILINEAR_INTERPOLATION` (all 4 corners valid) within temporal tolerance |
| `APPROXIMATE` | `NEAREST_NEIGHBOR` within tolerance, or `EXACT_GRID` with non-zero temporal offset |
| `UNAVAILABLE` | No valid observation within spatial/temporal tolerances (`matched_value = NULL`) |

---

## 5. API Contracts & Security

| Endpoint | Auth | Description |
| :--- | :--- | :--- |
| `POST /api/v1/internal/storms/{stormId}/environmental-links/generate` | `X-Internal-Token` | Idempotent generation of missing links for a storm |
| `POST /api/v1/internal/storms/{stormId}/environmental-links/recalculate` | `X-Internal-Token` | Recomputes and updates existing links without duplicates |
| `GET /api/v1/storms/{stormId}/environmental-links` | Public | Paginated retrieval (`page`, `size` capped at `[1, 500]`, filters: `dataset_type`, `match_quality`, `include_unavailable`); always filters `is_synthetic = false` |
| `GET /api/v1/storms/{stormId}/environmental-links/stats` | Public | Coverage and quality summary (`coverage_by_type`); always filters `is_synthetic = false` |

- Internal endpoints validate `X-Internal-Token` using constant-time `MessageDigest.isEqual` (`503` if unconfigured, `401` if missing/blank, `403` if invalid) and never log or return the token.
- Production mapping excludes `is_synthetic = true` datasets by default and returns `400 INVALID_REQUEST` if a synthetic `dataset_key` is requested with `allow_synthetic = false`.

---

## 6. Idempotency, Recalculation & Performance

- **Windowed Candidate Retrieval**: Computes the storm's bounding box and time window once per dataset, issuing a single indexed SQL query (`findWindowedCandidates` or `findWindowedCandidatesCrossingAntimeridian`) rather than querying per observation.
- **Bounded Batching**: Persists `StormEnvironmentalLink` entities in batches of `BATCH_SIZE = 200` within a `@Transactional` boundary.
- **Idempotency**: `generateLinks` skips already-linked `(storm_observation_id, dataset_id)` pairs; `recalculateLinks` updates existing rows in-place using the same unique key.

---

## 7. Automated Test Results

- **Java Maven Suite** (`mvn test`): **42 tests run, 0 failures, 0 errors, 0 skipped** (`BUILD SUCCESS`), including 6 integration tests in [StormEnvironmentalMappingTests.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/test/java/com/vorticast/StormEnvironmentalMappingTests.java) covering exact matching, bilinear interpolation, missing corner fallback, antimeridian interpolation, max distance rejection, temporal tie-breaking, historical/as-of future-leakage rejection, synthetic dataset isolation, `NULL` unavailable values, idempotent generation, recalculation, pagination, `X-Internal-Token` auth, invalid references, and `> 200` batching.
- **Python ML Suite** (`ml/.venv/bin/python -m pytest tests/ -v`): **16 passed in 7.19s**.

---

## 8. Known Limitations

- Authentic NOAA OISST v2.1 / TCHP datasets are not yet ingested; all mapping tests use isolated synthetic H2 fixtures.
- Docker Compose deployment has not yet been rebuilt/restarted to apply `V6__storm_environmental_links.sql` against the live PostgreSQL 16 container.
