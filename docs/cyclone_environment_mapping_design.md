# VortiCast Phase 9.3.4B.1: Cyclone-to-Environment Mapping Design

**Status:** Design-Only Specification (No code, migrations, models, or data modified)  
**Target Architecture:** Java 21 + Spring Boot (orchestration, matching, persistence, APIs) · PostgreSQL 16 (source of truth) · Python/FastAPI (ML inference & scientific preprocessing) · React + TypeScript (visualization)

---

## 1. Executive Summary & Architectural Principles

VortiCast already persists cyclone tracks (`storms`, `observations`) and grid-level environmental datasets (`environmental_datasets`, `environmental_ingestion_runs`, `environmental_observations`) in PostgreSQL. Currently, `environmental_observations` includes only a single nullable `storm_id` foreign key (`fk_env_obs_storm`), which cannot represent:
- Multiple storms referencing the same environmental grid observation.
- Spatial interpolation (e.g., bilinear interpolation across 4 surrounding grid corners).
- Match metadata (Haversine distance, temporal offset, quality flags, or explicit `UNAVAILABLE` status).
- Recalculation when an environmental dataset is updated.

This design introduces a dedicated **`storm_environmental_links`** association table and a Java-owned matching service (`StormEnvironmentalMappingService`) that associates each cyclone `Observation` with nearby `EnvironmentalObservation` records **without duplicating grid measurements**.

### Non-Negotiable Architectural Boundaries
- **Java (Spring Boot)** owns mapping orchestration, spatial/temporal matching logic (`GeospatialUtils.haversineDistanceKm`), transaction management, persistence, recalculation, and REST APIs.
- **PostgreSQL** remains the single source of truth for cyclone observations, environmental grid observations, and storm-to-environment links.
- **Python** remains restricted to NetCDF extraction (`ml/src/preprocessing/environmental_extractor.py`) and ML training/inference (`ml-service/`).
- **Missing data is never zero-filled** in PostgreSQL or Java matching outputs (`NULL` + `UNAVAILABLE`).

---

## 2. Existing Infrastructure Audit

| Component | Current Implementation | Mapping Implications |
| :--- | :--- | :--- |
| `storms` ([Storm.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/entity/Storm.java)) | `id`, `external_id` (unique), `basin`, `start_time`, `end_time` | Provides storm time bounds for candidate environmental query windowing. |
| `observations` ([Observation.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/entity/Observation.java)) | `id`, `storm_id`, `timestamp_utc`, `latitude`, `longitude`, `wind_speed_kts`, `central_pressure_mb`, `uq_storm_obs_source` | Primary anchor for cyclone track points; indexed by `(storm_id, timestamp_utc)`. |
| `environmental_datasets` ([EnvironmentalDataset.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/entity/EnvironmentalDataset.java)) | `id`, `dataset_key`, `dataset_type` (`SST`, `TCHP`), `data_category`, `source_name`, `source_version`, `units`, `is_synthetic` | `is_synthetic` gates production vs. test data; `dataset_type` & `units` normalize values for ML. |
| `environmental_observations` ([EnvironmentalObservation.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/entity/EnvironmentalObservation.java)) | `id`, `dataset_id`, `storm_id` (nullable), `valid_time_utc`, `latitude`, `longitude`, `measurement_value`, `units`, `quality_flag`, `uq_env_obs_dataset_point` | Shared grid-level truth. Existing `ix_env_obs_dataset_time (dataset_id, valid_time_utc)` needs a spatial extension for fast bounding-box lookups. |
| `GeospatialUtils` ([GeospatialUtils.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/util/GeospatialUtils.java)) | `haversineDistanceKm(lat1, lon1, lat2, lon2)` | Reused directly by Java matching service for exact kilometre distances. |

---

## 3. Architecture Diagram

```mermaid
flowchart LR
    subgraph Client_Admin["Client / Scheduler"]
        API_Caller["Frontend / Internal Trigger"]
    end

    subgraph Java_Backend["Java 21 + Spring Boot"]
        Ctrl["StormEnvironmentalController"]
        Svc["StormEnvironmentalMappingService"]
        Geo["GeospatialUtils (Haversine & Bilinear)"]
        Repo["Link / Observation / Dataset Repositories"]
    end

    subgraph PostgreSQL["PostgreSQL 16 (Source of Truth)"]
        Obs["observations"]
        EnvDS["environmental_datasets (is_synthetic)"]
        EnvObs["environmental_observations"]
        Links["storm_environmental_links"]
    end

    subgraph Python_ML["Python ML Service (Future v3.0)"]
        Feat["features.py (SST, TCHP, Quality, Offsets)"]
    end

    API_Caller -->|"POST /generate or /recalculate"| Ctrl
    Ctrl --> Svc
    Svc -->|"1. Load storm track"| Obs
    Svc -->|"2. Filter is_synthetic=false"| EnvDS
    Svc -->|"3. Windowed bbox query"| EnvObs
    Svc --> Geo
    Svc -->|"4. Batch upsert (size=200)"| Links
    Links -->|"Read linked features"| Feat
```

---

## 4. Database Schema Proposal (`storm_environmental_links`)

Future Flyway migration (`V6__storm_environmental_links.sql`, not created in this design phase):

```sql
CREATE TABLE IF NOT EXISTS storm_environmental_links (
    id INTEGER GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    storm_id INTEGER NOT NULL,
    storm_observation_id INTEGER NOT NULL,
    dataset_id INTEGER NOT NULL,
    environmental_observation_id INTEGER,
    dataset_type VARCHAR(32) NOT NULL,
    variable_name VARCHAR(64) NOT NULL,
    matched_value DOUBLE PRECISION,
    units VARCHAR(32),
    spatial_method VARCHAR(32) NOT NULL,
    temporal_method VARCHAR(32) NOT NULL,
    match_quality VARCHAR(32) NOT NULL,
    spatial_distance_km DOUBLE PRECISION,
    temporal_offset_seconds BIGINT,
    env_valid_time_utc TIMESTAMPTZ,
    env_latitude DOUBLE PRECISION,
    env_longitude DOUBLE PRECISION,
    is_synthetic BOOLEAN NOT NULL DEFAULT FALSE,
    mapping_algorithm_version VARCHAR(32) NOT NULL DEFAULT '1.0.0',
    provenance JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at_utc TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at_utc TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_sel_storm
        FOREIGN KEY (storm_id) REFERENCES storms (id) ON DELETE CASCADE,
    CONSTRAINT fk_sel_storm_obs
        FOREIGN KEY (storm_observation_id) REFERENCES observations (id) ON DELETE CASCADE,
    CONSTRAINT fk_sel_dataset
        FOREIGN KEY (dataset_id) REFERENCES environmental_datasets (id) ON DELETE CASCADE,
    CONSTRAINT fk_sel_env_obs
        FOREIGN KEY (environmental_observation_id) REFERENCES environmental_observations (id) ON DELETE SET NULL,
    CONSTRAINT uq_storm_env_link_obs_dataset
        UNIQUE (storm_observation_id, dataset_id)
);

CREATE INDEX IF NOT EXISTS ix_sel_storm_id ON storm_environmental_links (storm_id);
CREATE INDEX IF NOT EXISTS ix_sel_storm_type_quality ON storm_environmental_links (storm_id, dataset_type, match_quality);
CREATE INDEX IF NOT EXISTS ix_sel_env_obs_id ON storm_environmental_links (environmental_observation_id);
CREATE INDEX IF NOT EXISTS ix_sel_dataset_id ON storm_environmental_links (dataset_id);
```

### Supporting Index on Existing Table
To accelerate windowed spatial+temporal lookups without modifying existing data semantics:
```sql
CREATE INDEX IF NOT EXISTS ix_env_obs_dataset_time_lat_lon
    ON environmental_observations (dataset_id, valid_time_utc, latitude, longitude);
```

### Key Design Decisions
1. **No Environmental Duplication & Many-to-One Sharing**: `environmental_observations` remains the single deduplicated grid table. Multiple storms passing near the same grid point at the same time create distinct rows in `storm_environmental_links` that reference the same `environmental_observation_id`.
2. **Idempotent Upsert Key**: `uq_storm_env_link_obs_dataset (storm_observation_id, dataset_id)` guarantees at most one link per cyclone observation per environmental dataset, enabling deterministic recalculation.
3. **Explicit Missingness**: When no valid environmental observation exists within tolerances, a link row is still persisted with `environmental_observation_id = NULL`, `matched_value = NULL`, `units = NULL`, and `match_quality = 'UNAVAILABLE'`. **Zero is never substituted.**
4. **Nullable `environmental_observation_id` for Interpolation**: For `BILINEAR_INTERPOLATION`, `environmental_observation_id` references the **nearest** of the 4 corner observations (for relational traceability), while all 4 corner IDs and interpolation weights are recorded in `provenance` JSONB.

---

## 5. Matching Algorithms & Tolerances

### 5.1 Temporal Matching Strategy
1. **Windowed Candidate Fetch**: Query candidate `environmental_observations` for `dataset_id` where `valid_time_utc` is within `[obs_time - max_time_offset_hours, obs_time + max_time_offset_hours]`.
2. **Timestamp Selection**:
   - **Exact Timestamp (`EXACT_TIMESTAMP`)**: `|env_time - obs_time| == 0` seconds.
   - **Nearest Timestamp (`NEAREST_TIMESTAMP`)**: Select the available timestamp minimizing `|env_time - obs_time|`.
   - **Tie-Breaking Rule**: If two timestamps are equidistant (e.g., ±3h), prefer the **earlier** timestamp (`env_time <= obs_time`) to prevent future information leakage in forecasting workflows.
3. **Signed Temporal Offset**: Store `temporal_offset_seconds = env_valid_time_utc.getEpochSecond() - obs.getTimestampUtc().getEpochSecond()`.

### 5.2 Spatial Matching Strategy (At Matched Timestamp)
Given cyclone point $(\phi_s, \lambda_s)$:
1. **Bounding-Box Pre-Filter**: Restrict candidate grid points at the matched timestamp to $|\phi - \phi_s| \le \Delta\phi_{\text{deg}}$ and wrapped longitude difference $|\Delta\lambda| \le \Delta\lambda_{\text{deg}}$ (handling the $\pm 180^\circ$ antimeridian).
2. **Exact Gridpoint (`EXACT_GRID`)**:
   - If a grid point has Haversine distance $d \le 1.5\text{ km}$ (or coordinate delta $\le 0.01^\circ$), select it directly (`matched_value = grid_obs.value`).
3. **Bilinear Interpolation (`BILINEAR_INTERPOLATION`)**:
   - Applicable for continuous gridded products (e.g., $0.25^\circ$ NOAA OISST v2.1, TCHP grids) when 4 valid surrounding corners $(\phi_0, \lambda_0), (\phi_0, \lambda_1), (\phi_1, \lambda_0), (\phi_1, \lambda_1)$ bracket $(\phi_s, \lambda_s)$ with cell span $\Delta\phi \le 0.5^\circ$ and $\Delta\lambda \le 0.5^\circ$.
   - Compute fractional weights $w_\phi = \frac{\phi_s - \phi_0}{\phi_1 - \phi_0}$, $w_\lambda = \frac{\lambda_s - \lambda_0}{\lambda_1 - \lambda_0}$:
     $$v_{\text{interp}} = (1-w_\phi)(1-w_\lambda)v_{00} + (1-w_\phi)w_\lambda v_{01} + w_\phi(1-w_\lambda)v_{10} + w_\phi w_\lambda v_{11}$$
   - `spatial_distance_km` records the Haversine distance to the nearest of the 4 corners; `env_latitude`/`env_longitude` record $(\phi_s, \lambda_s)$ or nearest corner (recorded in `provenance`).
   - If **any** of the 4 corners is missing (e.g., land mask / coastline / ice), **do not** zero-fill or partially interpolate with 0; fall back to Nearest-Neighbour.
4. **Nearest-Neighbour (`NEAREST_NEIGHBOR`)**:
   - Select the single valid grid point minimizing `GeospatialUtils.haversineDistanceKm(obsLat, obsLon, gridLat, gridLon)` provided $d \le \text{max\_distance\_km}$.
5. **No Match (`NONE`)**:
   - If no valid point exists within `max_distance_km` and `max_time_offset_hours`, record `match_quality = 'UNAVAILABLE'`, `matched_value = NULL`.

### 5.3 Default Tolerances & Justification

| Parameter | Default Value | Configurable Range | Meteorological & Grid Justification |
| :--- | :--- | :--- | :--- |
| `max_distance_km` | **50.0 km** | 10.0 – 150.0 km | On a $0.25^\circ \times 0.25^\circ$ grid (e.g., NOAA OISST v2.1), grid spacing is ~27.8 km at the equator (half-diagonal ~19.6 km). A 50 km radius spans ~1.8 grid cells, allowing coastal cyclone observations to match adjacent open-ocean pixels without pulling unrepresentative distant SSTs. |
| `exact_distance_km` | **1.5 km** | 0.5 – 5.0 km | Accounts for floating-point rounding and ~0.01° coordinate precision. |
| `max_time_offset_hours` | **12 hours** | 1 – 24 hours | NOAA OISST v2.1 provides daily mean fields (12:00 UTC or 00:00 UTC), while IBTrACS best-track observations are 6-hourly (`00, 06, 12, 18 UTC`). A ±12h window guarantees coverage of daily SST/TCHP analyses while rejecting multi-day stale fields. |

---

## 6. Quality Flags

| `match_quality` | Condition | `matched_value` |
| :--- | :--- | :--- |
| `EXACT` | `spatial_method == EXACT_GRID` AND `temporal_method == EXACT_TIMESTAMP` | Direct grid value |
| `INTERPOLATED` | `spatial_method == BILINEAR_INTERPOLATION` (all 4 corners valid) AND `\|temporal_offset_seconds\| <= max_time_offset_hours * 3600` | Bilinearly interpolated value |
| `APPROXIMATE` | `spatial_method == NEAREST_NEIGHBOR` ($1.5\text{ km} < d \le \text{max\_distance\_km}$) OR (`EXACT_GRID` with non-zero temporal offset within tolerance) | Nearest valid grid value |
| `UNAVAILABLE` | No valid grid observation within spatial and temporal tolerances | `NULL` (never `0.0`) |

---

## 7. Provenance & Synthetic Data Isolation

### 7.1 Per-Mapping Provenance (`provenance` JSONB)
Every row in `storm_environmental_links` stores structured JSONB provenance:
```json
{
  "dataset_key": "noaa-oisst-v2.1-2023-02",
  "source_name": "NOAA_OISST",
  "source_version": "v2.1",
  "tolerances": {
    "max_distance_km": 50.0,
    "max_time_offset_hours": 12
  },
  "corners": [
    {"env_obs_id": 101, "lat": -14.625, "lon": 110.125, "value": 28.3, "weight": 0.35},
    {"env_obs_id": 102, "lat": -14.625, "lon": 110.375, "value": 28.5, "weight": 0.15},
    {"env_obs_id": 103, "lat": -14.375, "lon": 110.125, "value": 28.4, "weight": 0.35},
    {"env_obs_id": 104, "lat": -14.375, "lon": 110.375, "value": 28.6, "weight": 0.15}
  ],
  "recalculated_at_utc": "2026-11-30T17:00:00Z"
}
```

### 7.2 Synthetic Data Exclusion
- Production mapping queries `environmental_datasets` with **`is_synthetic = FALSE`**.
- `storm_environmental_links.is_synthetic` mirrors `environmental_datasets.is_synthetic`.
- Synthetic fixtures (`is_synthetic = TRUE`) are only eligible when `allow_synthetic = true` is explicitly passed on internal/test mapping calls.
- Production ML feature assembly and public storm-environment endpoints **strictly filter `is_synthetic = FALSE`**.

### 7.3 Recalculation on Dataset Update
When an environmental dataset is re-ingested or updated:
1. Invoke recalculation for `(stormId, datasetId)` (or across storms overlapping `[coverage_start_utc, coverage_end_utc]`).
2. Run inside a single `@Transactional` method in Java, upserting on `(storm_observation_id, dataset_id)` in batches of `200` (`BATCH_SIZE = 200`), updating `matched_value`, `match_quality`, `spatial_distance_km`, `temporal_offset_seconds`, `provenance`, and `updated_at_utc`.

---

## 8. Proposed Java REST API Contracts (Design Only)

All endpoints live in Java (`StormEnvironmentalController` under `/api/v1`). Mutating/compute endpoints require `X-Internal-Token` authentication using the existing constant-time `MessageDigest.isEqual` pattern in [EnvironmentalController.java](file:///home/pramstappen/Projects/VortiCast/VortiCast/backend-java/src/main/java/com/vorticast/controller/EnvironmentalController.java).

| Method & Path | Auth | Purpose | Request / Query Params | Response Summary |
| :--- | :--- | :--- | :--- | :--- |
| `POST /api/v1/internal/storms/{stormId}/environmental-links/generate` | `X-Internal-Token` | Generate missing links for a storm | `{ dataset_keys?, dataset_types?, max_distance_km?, max_time_offset_hours?, prefer_interpolation?, allow_synthetic? }` (`allow_synthetic` defaults `false`) | `200 OK`: `{ storm_id, links_created, links_updated, unavailable_count, datasets_processed }` |
| `POST /api/v1/internal/storms/{stormId}/environmental-links/recalculate` | `X-Internal-Token` | Force recalculation of existing links (e.g., after dataset update) | Same as above + optional `dataset_key` filter | `200 OK`: `{ storm_id, links_recalculated, quality_breakdown }` |
| `GET /api/v1/storms/{stormId}/environmental-links` | Public read | Retrieve environmental values linked to storm observations | `?dataset_type=SST&include_unavailable=false&page=0&size=200` (always `is_synthetic=false` on public endpoint) | `200 OK`: `{ storm_id, total, items: [{ storm_observation_id, timestamp_utc, dataset_key, dataset_type, matched_value, units, match_quality, spatial_distance_km, temporal_offset_seconds }] }` |
| `GET /api/v1/storms/{stormId}/environmental-links/stats` | Public read | Mapping coverage and quality summary for a storm | `?dataset_type=SST` | `200 OK`: `{ storm_id, total_observations, coverage_by_type: { SST: { exact, interpolated, approximate, unavailable, mean_distance_km, mean_abs_time_offset_seconds } } }` |

---

## 9. Performance & Batch Processing Strategy

- **Single-Query Track & Window Load**: For a storm with $N$ observations (typically 20–120 points), load all `Observation` rows once, compute global `[minTime - maxOffset, maxTime + maxOffset]` and `[minLat - pad, maxLat + pad]` bounds, and fetch candidate `EnvironmentalObservation` rows in a single SQL query using `ix_env_obs_dataset_time_lat_lon`.
- **In-Memory Matching**: Group candidates by `valid_time_utc` in Java `TreeMap<Instant, List<EnvironmentalObservation>>` for $O(\log T)$ temporal lookup and fast spatial filtering.
- **Batched Persistence**: Upsert `storm_environmental_links` in chunks of `200` (consistent with `EnvironmentalPersistenceService.BATCH_SIZE`), avoiding N+1 queries.
- **Antimeridian Handling**: Normalize longitude differences via `((dlon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0` so Pacific storms crossing $\pm 180^\circ$ match seamlessly.

---

## 10. Future ML Integration Design (v3.0+ Feature Contract)

Existing v1.0.0 and v2.0.0 models in [features.py](file:///home/pramstappen/Projects/VortiCast/VortiCast/ml-service/app/ml/features.py) use 16 track/intensity features and **must remain untouched**. A future v3.0.0 environmental-aware model will extend the feature contract with:

| Feature Name | Type | Source / Units | Missingness Handling |
| :--- | :--- | :--- | :--- |
| `sst_c` | `float \| None` | `matched_value` normalized to `degC` (`K - 273.15` if Kelvin) | Explicit missingness flag (`sst_available = 0`) + training-fold median imputation; **never** raw `0.0` |
| `tchp_kj_cm2` | `float \| None` | `matched_value` in `kJ/cm2` | Explicit missingness flag (`tchp_available = 0`) + training-fold median imputation |
| `sst_distance_km` | `float \| None` | `spatial_distance_km` | `None` when `UNAVAILABLE` |
| `sst_time_offset_hours` | `float \| None` | `temporal_offset_seconds / 3600.0` | `None` when `UNAVAILABLE` |
| `sst_quality_code` | `int` | `EXACT=3, INTERPOLATED=2, APPROXIMATE=1, UNAVAILABLE=0` | Ordinal quality indicator |
| `tchp_distance_km` | `float \| None` | `spatial_distance_km` | `None` when `UNAVAILABLE` |
| `tchp_time_offset_hours` | `float \| None` | `temporal_offset_seconds / 3600.0` | `None` when `UNAVAILABLE` |
| `tchp_quality_code` | `int` | `EXACT=3, INTERPOLATED=2, APPROXIMATE=1, UNAVAILABLE=0` | Ordinal quality indicator |

---

## 11. Testing Strategy

1. **Unit Tests (Java)**:
   - Exact grid match, nearest-neighbour fallback when 1 of 4 bilinear corners is missing, full 4-corner bilinear interpolation math, antimeridian ($\pm 180^\circ$) wrap-around, equidistant timestamp tie-breaking (earlier preferred), and `UNAVAILABLE` (`matched_value == null`) when out of tolerance.
2. **Integration Tests (Spring Boot + H2 / PostgreSQL)**:
   - Two storms referencing the same `EnvironmentalObservation` without duplicating `environmental_observations` rows.
   - `is_synthetic = true` excluded when `allow_synthetic = false`.
   - Idempotent recalculation updating existing `storm_environmental_links` rows without duplicates.
   - `X-Internal-Token` security checks (`503` / `401` / `403`).

---

## 12. Risks & Unresolved Decisions

1. **Unit Normalization at Link Time vs. Query Time**: Storing `matched_value` in the dataset's native units (e.g., `K` vs `degC`) preserves raw fidelity, but ML consumers require `degC`. Decision needed on whether `storm_environmental_links` stores native units (recommended for fidelity) and normalizes in a DTO/ML adapter, or normalizes on write.
2. **Multiple Datasets of the Same Type**: If two SST datasets (e.g., NOAA OISST v2.1 and ERA5 SST) both cover a storm, `GET /environmental-links` or ML feature extraction will need a deterministic dataset precedence rule.
3. **Antimeridian Bounding-Box SQL**: Standard `BETWEEN` in SQL fails when `minLon > maxLon` across $\pm 180^\circ$; the repository query must split into `(lon >= minLon OR lon <= maxLon)` when crossing $\pm 180^\circ$.
4. **Authentic Data Availability**: Real NOAA OISST v2.1 / TCHP ingestion remains pending network/data availability; all initial mapping verification should use synthetic fixtures with `is_synthetic = TRUE`.

---

## 13. Recommended Implementation Sequence

1. **Phase 9.3.4B.2**: Add Flyway `V6__storm_environmental_links.sql` (table, constraints, and `ix_env_obs_dataset_time_lat_lon`), `StormEnvironmentalLink` JPA entity, and repository.
2. **Phase 9.3.4B.3**: Implement `StormEnvironmentalMappingService` (windowed fetch, temporal/spatial matching, bilinear interpolation, Haversine distance, provenance, batch upsert) and `StormEnvironmentalController` endpoints with unit & integration tests.
3. **Phase 9.3.4B.4**: Verify end-to-end mapping using synthetic SST/TCHP fixtures against live PostgreSQL, confirming `is_synthetic` isolation and multi-storm sharing.
4. **Phase 9.4+**: When authentic NOAA OISST v2.1 & TCHP datasets are ingested, run production mapping and build the v3.0.0 ML feature pipeline.
