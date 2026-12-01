# VortiCast Phase 9.3.4A.1: Environmental Data Integration Readiness Audit (NOAA OISST v2.1)

**Audit Verdict:** **READY WITH ISSUES**

---

## 1. Existing Implementation Overview

Phase 9.3.3 / 9.3.3.2 established the environmental data infrastructure across PostgreSQL, Java Spring Boot, and Python:
- **PostgreSQL (`V5__environmental_datasets.sql`)**: Defines `environmental_datasets`, `environmental_ingestion_runs`, and `environmental_observations` (`measurement_value`, `uq_env_obs_dataset_point (dataset_id, valid_time_utc, latitude, longitude)`).
- **Java Backend (`backend-java/`)**:
  - `EnvironmentalIngestionService` orchestrates `EnvironmentalAuditService` (`Propagation.REQUIRES_NEW` for `RUNNING` / `COMPLETED` / `FAILED`) and `EnvironmentalPersistenceService` (`@Transactional` bounded batching with `BATCH_SIZE = 200`).
  - Enforces immutable dataset metadata (`409 CONFLICT`), physical bounds (`SST` `[-2.0, 42.0] °C` / `[271.15, 315.15] K`; `TCHP` `[0.0, 350.0] kJ/cm²`), `Double.isFinite`, unit validation, and `X-Internal-Token` fail-closed auth.
  - Exposes `GET /api/v1/environmental/datasets` (filtering by `dataset_type`, `data_category`, `is_synthetic`) and `GET /api/v1/environmental/datasets/{datasetKey}/observations`.
- **Python Extractor (`ml/src/preprocessing/environmental_extractor.py`)**:
  - Reads 2D/3D/4D NetCDF4 files, computes SHA-256 checksums, normalizes longitudes, filters masked/`NaN`/out-of-bounds values, deduplicates points, and POSTs JSON to Java.

---

## 2. NOAA OISST v2.1 Compatibility Assessment

> **Important:** Authentic NOAA OISST v2.1 files were not downloaded or inspected in this audit. Findings below distinguish **verified code behavior** from **structural assumptions requiring authentic-file validation**.

| Aspect | Verified Behavior in Codebase | Gap / Risk for Authentic NOAA OISST v2.1 |
| :--- | :--- | :--- |
| **Dimensionality (`zlev`)** | `environmental_extractor.py` supports 4D `(time, depth, lat, lon)` when `--depth-var` and `--depth-index`/`--depth-value` are provided. | Authentic NOAA OISST v2.1 daily NetCDF files commonly include a singleton `zlev` dimension (`(time, zlev, lat, lon)`). Default `depth_var="depth"` will fail unless `--depth-var zlev --depth-index 0` is supplied (or auto-handled for singleton `zlev`? No—explicit selector is required by policy). |
| **Packed `int16` (`scale_factor`/`add_offset`)** | `netCDF4.Dataset` enables `auto_maskandscale` by default. | Tested only on `float32` synthetic fixtures; has **not** been validated against an authentic packed `short` (`int16`) OISST variable. |
| **Longitude (`0..360`)** | `_normalize_lon()` converts negative longitudes to `0..360` when `min(grid_lons) >= 0`, and converts extracted grid longitudes back to `[-180, 180)`. | Safe for standard `0.125..359.875` grids; needs authentic-file verification at the `0°`/`360°` seam (`359.875°E` vs `-0.125°W`). |
| **Latitude ordering** | `np.argmin(np.abs(lats - target_lat))` is order-independent for 1D arrays. | Safe for ascending or descending 1D `lat`; assumes 1D coordinate vectors. |
| **Units (`degC`)** | Both Python and Java accept `degC`, `C`, `celsius`, `K`, `kelvin`. | Compatible with standard OISST `degC` (`Celsius`). |

---

## 3. Environmental Metadata & Provenance Assessment

- **Verified**: `environmental_datasets` already includes all required fields for NOAA OISST v2.1: `dataset_key`, `dataset_type` (`SST`), `data_category` (`OBSERVATIONAL`), `source_name` (`NOAA_NCEI`), `source_version` (`v2.1`), `variable_name` (`sst`), `units` (`degC`), `spatial_resolution` (`0.25 deg`), `temporal_resolution` (`daily`), `coverage_start_utc`, `coverage_end_utc`, `geographic_coverage` (`Global`), `storage_reference`, `checksum_sha256`, `provenance`, and `is_synthetic` (`false`).
- **Gap**: `environmental_extractor.py` does not currently accept or emit `source_version`, `spatial_resolution`, `temporal_resolution`, `coverage_start_utc`, `coverage_end_utc`, or `geographic_coverage` in its JSON payload (they remain `null` unless passed or populated).

---

## 4. Missing-Value & Coordinate Handling Assessment

- **Verified**:
  - `np.ma.is_masked(raw_val)` and `math.isfinite(val)` discard `_FillValue`, `NaN`, and `±Inf` without substituting `0.0`.
  - Java `EnvironmentalPersistenceService` enforces `Double.isFinite` and physical bounds (`[-2.0, 42.0] °C`) and counts invalid points in `records_rejected`.
- **Gap**:
  - `environmental_extractor.py` extracts nearest-gridpoint values (`argmin`) rather than bilinear interpolation, and does not check land/sea-ice masks (`ice`) or `err` (OISST error estimate) variables if present.

---

## 5. Cyclone-to-Environment Mapping Readiness

- **Verified**:
  - `environmental_observations` has `storm_id` FK (`storms.id`) and `EnvironmentalObservationRepository.findByStormIdOrderByValidTimeUtcAsc(Integer stormId)`.
  - Unknown `storm_external_id` values are accepted with `storm = null`, `quality_flag = "STORM_UNLINKED"`, and a warning in `environmental_ingestion_runs.metadata`.
- **Gaps**:
  1. **No storm-centric or spatial/temporal query API**: `EnvironmentalController` only exposes `GET /api/v1/environmental/datasets/{datasetKey}/observations` (no endpoint to query observations by `storm_id`, `valid_time_utc` range, or lat/lon bounding box).
  2. **Single `storm_id` per grid point**: `uq_env_obs_dataset_point (dataset_id, valid_time_utc, latitude, longitude)` means two storms near the same grid cell/timestamp in one dataset cannot both own `storm_id` on that row.
  3. **No temporal-offset metadata**: Daily OISST matched to 6-hourly IBTrACS fixes via nearest timestamp does not record `time_offset_hours` or spatial distance (`distance_km`) between the storm fix and the grid cell.

---

## 6. Synthetic-Data Isolation Assessment

- **Verified**:
  - `environmental_datasets.is_synthetic` (`NOT NULL DEFAULT FALSE`) separates synthetic and authentic datasets.
  - `EnvironmentalPersistenceService` rejects any attempt to flip `is_synthetic` on an existing `dataset_key` with HTTP `409 CONFLICT`.
  - `GET /api/v1/environmental/datasets?is_synthetic=false` filters out synthetic datasets.
  - Current ML training (`ml/src/training/train_v2.py`) and inference (`ml-service/`) do **not** read `environmental_observations`, so synthetic fixtures cannot enter production predictions today.
- **Recommendation**: Any future Java service or SQL query feeding ML v3 training/inference must explicitly join `environmental_datasets` with `WHERE d.is_synthetic = FALSE`.

---

## 7. Identified Risks & Limitations

1. **Unverified against authentic NOAA OISST v2.1 NetCDF**: `zlev` dimension naming, `int16` packed scaling, and `0°/360°` seam behavior are not yet tested on a real NOAA file.
2. **Incomplete dataset metadata from Python CLI**: `environmental_extractor.py` omits `source_version`, `spatial_resolution`, `temporal_resolution`, `coverage_start_utc`, `coverage_end_utc`, and `geographic_coverage`.
3. **Missing storm-level / bbox retrieval API**: Java lacks `GET /api/v1/storms/{stormId}/environmental` or time/bbox query parameters on environmental observations.
4. **In-memory point list**: `environmental_extractor.py` builds a single JSON request payload for all points; multi-year global extractions (24,627+ IBTrACS fixes) will need chunked batching in Python similar to `sync_to_backend.py`.

---

## 8. Recommended Implementation Steps (Pre-Authentic OISST Integration)

1. Extend `environmental_extractor.py` with optional metadata CLI flags (`--source-version`, `--spatial-resolution`, `--temporal-resolution`, `--geographic-coverage`), automatic `coverage_start_utc`/`coverage_end_utc` derivation from the NetCDF `time` axis, and chunked batch submission (`--batch-size`).
2. Add a read endpoint in `EnvironmentalController` (e.g., `GET /api/v1/storms/{stormId}/environmental?is_synthetic=false`) backed by `EnvironmentalObservationRepository.findByStormIdOrderByValidTimeUtcAsc` (filtering out `is_synthetic=true` by default for operational consumers).
3. Inspect one authentic NOAA OISST v2.1 sample file (`ncdump -h`) once available to confirm `zlev`, `scale_factor`, `add_offset`, and `_FillValue` attributes before running bulk historical ingestion.

---

## 9. Exact Files Likely to Require Modification

- `ml/src/preprocessing/environmental_extractor.py` (metadata flags, coverage timestamps, chunked batching)
- `ml/tests/test_environmental_extractor.py` (packed `int16` + `zlev` + `0..360` seam tests)
- `backend-java/src/main/java/com/vorticast/controller/EnvironmentalController.java` (storm-scoped / time-window read endpoint)
- `backend-java/src/main/java/com/vorticast/service/EnvironmentalIngestionService.java` (storm-scoped query with `is_synthetic` filter)
- `backend-java/src/main/java/com/vorticast/repository/EnvironmentalObservationRepository.java` (query filtering by `stormId` and `dataset.isSynthetic`)
- `backend-java/src/test/java/com/vorticast/EnvironmentalIngestionTests.java` (tests for storm-scoped environmental retrieval excluding synthetic data)

---

## 10. Tests Required Before Authentic Data Integration

1. **Packed `int16` OISST-like NetCDF test** in `test_environmental_extractor.py` verifying `scale_factor`, `add_offset`, `_FillValue`, and `zlev` singleton depth extraction.
2. **Longitude `0..360` seam test** (`lon = 359.875` / `-0.125`) in `test_environmental_extractor.py`.
3. **Chunked batch ingestion test** verifying multi-batch `environmental_extractor.py` runs preserve idempotency and accurate run counts.
4. **Java storm-scoped retrieval test** verifying `is_synthetic=true` observations are excluded when querying authentic storm environmental context.

---

## 11. Phase 9.3.4A.2 Readiness Updates & Recommended Storm-Mapping Model

### 11.1 Readiness Fixes Implemented
- **NetCDF Compatibility (`ml/src/preprocessing/environmental_extractor.py`)**:
  - Explicitly enabled `ds.set_auto_maskandscale(True)` so `netCDF4` applies `scale_factor`, `add_offset`, `_FillValue`, and `missing_value` exactly once (no double-scaling).
  - Added automatic resolution for singleton 4D depth dimensions (`time x zlev x lat x lon` where `shape[1] == 1`) while still rejecting non-singleton 4D variables unless `--depth-index` or `--depth-value` is explicitly supplied.
  - Added `--source-version`, `--spatial-resolution`, `--temporal-resolution`, and `--geographic-coverage` CLI flags, automatic `coverage_start_utc`/`coverage_end_utc` extraction from the NetCDF `time` axis, and `metadata.source_file_name` / `metadata.source_product_id` provenance fields.
  - Verified against synthetic packed `int16` + singleton `zlev` + `0..360` longitude + descending latitude fixtures (`test_environmental_extractor.py`).

### 11.2 Recommended Storm-to-Environment Mapping Data Model
`environmental_observations` represents **grid-level** measurements keyed by `uq_env_obs_dataset_point (dataset_id, valid_time_utc, latitude, longitude)`. Do **not** duplicate grid observations for multiple storms.

When storm-to-environment linking is needed for ML v3 feature engineering or analytics, introduce a dedicated mapping table in a future Flyway migration (`V6__storm_environmental_links.sql`):
- `storm_environmental_links (id, storm_id FK -> storms.id, environmental_observation_id FK -> environmental_observations.id, time_offset_hours DOUBLE PRECISION, spatial_distance_km DOUBLE PRECISION, created_at_utc TIMESTAMPTZ)`
- `UNIQUE (storm_id, environmental_observation_id)`

### 11.3 Remaining Limitations
- Authentic NOAA OISST v2.1 files have not yet been inspected or ingested; authentic-file validation remains required before declaring production NOAA compatibility.
- Storm-scoped read endpoints (`GET /api/v1/storms/{stormId}/environmental`) and chunked Python batch submission remain for the authentic-data ingestion phase.

---

**Final Verdict:** **READY WITH ISSUES** — NetCDF compatibility (singleton `zlev`, packed `int16` scaling/masking, `0..360` longitudes) and full dataset provenance emission are now implemented and verified on synthetic fixtures; authentic NOAA OISST v2.1 file validation remains pending until an authentic file is available.
