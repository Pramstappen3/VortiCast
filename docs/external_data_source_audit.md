# VortiCast Phase 9.3.1: External Weather & Satellite Data Source and Architecture Audit

## 1. Executive Summary

VortiCast currently ingests historical cyclone best-track records (NOAA IBTrACS v04r01: 412 storms, 24,610 observations) into PostgreSQL via a Java Spring Boot batch ingestion pipeline (`StormIngestionService` / `IngestionController`) and serves Ridge regression track and intensity forecasts (`v1.0.0` active, `v2.0.0` staged) from a Python FastAPI `ml-service` using kinematic track features only (position, motion deltas, wind, pressure, and lead time).

To evolve VortiCast into an operationally capable cyclone monitoring and forecasting platform—particularly for the **North Indian Ocean (NIO)** and global basins—the platform needs environmental context (atmospheric steering winds, vertical wind shear, sea surface temperature, ocean heat content, and satellite convective structure) alongside near-real-time advisory/telemetry feeds.

**Top 3 Recommended Integrations:**
1. **NOAA GFS (AWS Open Data `s3://noaa-gfs-pds` / NCEP NOMADS)** — Best immediate atmospheric source: global 0.25° GRIB2 fields updated 4× daily (00/06/12/18Z), zero authentication, public domain, providing steering winds, pressure, humidity, and shear.
2. **ERA5 Reanalysis (Copernicus Climate Data Store)** — Essential historical atmospheric/SST counterpart to IBTrACS: hourly 0.25° global reanalysis under CC-BY-4.0, enabling aligned historical feature engineering for ML retraining.
3. **NOAA OISST v2.1 & AOML Tropical Cyclone Heat Potential (TCHP)** (paired with **NASA GIBS WMTS** for zero-auth frontend satellite overlays) — Best immediate oceanographic & visual layers: daily 0.25° NetCDF SST and TCHP via ERDDAP/THREDDS with no authentication, plus zero-auth NASA GIBS infrared/visible map tiles in React/Leaflet.

**Critical Architectural Principle:** Java Spring Boot remains the sole orchestration, scheduling, validation, metadata/provenance, and persistence authority. Python (`ml/` and `ml-service/`) handles only scientific raster/GRIB/NetCDF/HDF5 parsing, geospatial feature extraction, and ML training/inference. Large raw imagery and gridded files belong on object/filesystem storage with SHA-256 checksums and metadata registered in PostgreSQL—not as database BLOBs.

---

## 2. Existing Architecture Assessment

| Component | Current State | Reusable Assets for Phase 9.3.2+ | Gaps / Missing Infrastructure |
| :--- | :--- | :--- | :--- |
| **PostgreSQL (`backend-java/.../db/migration/`)** | Flyway `V1`–`V4` (`storms`, `observations`, `predictions`, `prediction_explanations`, `model_evaluations`, `data_ingestion_runs`). | `data_ingestion_runs` tracks dataset version, SHA-256 checksum, counts, and JSONB metadata; `observations` has `uq_storm_obs_source`. | No tables for gridded environmental variables (SST, OHC, wind shear) or external artifact/imagery file references (`external_data_artifacts`). |
| **Java Backend (`backend-java/`)** | Spring Boot 3.4.3 (Java 21), `spring-boot-starter-web`, `data-jpa`, `validation`, `flyway`. `StormIngestionService` + `IngestionController` (`X-Internal-Token`). | Constant-time `X-Internal-Token` auth (`IngestionController`, `ModelPerformanceController`); `RestClient`/`RestTemplate`; Spring `@Scheduled` support. | No scheduled external polling jobs, no retry/backoff queue for external downloads, no NetCDF/GRIB metadata registration service, no object/file storage abstraction. |
| **Python ML Service (`ml-service/`)** | FastAPI serving `VersionedTrackModel` & `VersionedIntensityModel`. `PredictionRequest` accepts only `observations` (`timestamp_utc`, `lat`, `lon`, `wind_speed_kts`, `central_pressure_mb`) and `forecast_horizon_hours`. | Clean Pydantic schemas and versioned model loader (`VORTICAST_MODEL_VERSION`). | Cannot consume environmental covariates (SST, OHC, shear, IR brightness temp) without extending `PredictionRequest` and retraining models. |
| **Python Training (`ml/`)** | `ibtracs_acquisition.py`, `ibtracs_cleaner.py`, `sync_to_backend.py`, `train_v2.py`. | Reproducible acquisition with `.meta.json` SHA-256 checksums; `sync_to_backend.py` batch client. | No GRIB2/NetCDF/HDF5 feature-extraction pipeline (`xarray`, `cfgrib`, `h5py` not in production inference image). |
| **Frontend (`frontend/`)** | React + TypeScript + Vite + Leaflet (`CycloneMap.tsx`) + Recharts. | `CycloneMap.tsx` already renders Leaflet tile layers via `VITE_MAP_TILE_URL`. | No time-enabled satellite tile layer toggle (e.g., NASA GIBS WMTS) or environmental telemetry cards (SST/OHC). |

---

## 3. Data Source Comparison Tables

> **Note:** Specifications below are derived from official provider documentation. Items marked *Unconfirmed* require direct portal registration/inspection before implementation.

### 3A. Satellite Imagery & Atmospheric Observations

| Source | Category | Variables | Coverage | Temporal Res. | Spatial Res. | Historical Archive | Near-Real-Time & Latency | Format | Access Method | Auth | Licensing | Complexity | VortiCast Suitability |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **ISRO MOSDAC (INSAT-3D / 3DR)** | Satellite | VIS, SWIR, MWIR, TIR-1/2 (cloud-top temp), WV, derived AMVs/SST | Indian Ocean & South Asia | 25–30 min full-disk; 15 min sector/staggered | 1 km (VIS/SWIR), 4 km (MWIR/TIR), 8 km (WV) | Yes (portal catalog) | Conditional: General users ~3-day lag on L1; NRT requires approval | HDF5, NetCDF | MOSDAC Data Download API (`config.json`), SFTP, Web Cart | Registration + admin approval | Restricted; portal terms, no unrestricted redistribution | High | **High** (NIO), **Medium** (ops latency) |
| **NASA GIBS / Worldview** | Satellite (Visual Tiles) | True color, IR, WV, SST, precipitation overlays | Global | Daily & sub-daily (layer-dependent) | Pre-rendered WMTS zoom levels (~250 m–2 km) | Multi-year archive via `{Time}` | Yes (typically ~3–5 h depending on sensor) | PNG / JPEG tiles | WMTS / WMS RESTful tiles | **None** | Open / NASA Earthdata public | **Low** | **High** (Frontend map overlays) |
| **NASA Earthdata (MODIS / VIIRS / GPM)** | Satellite (Raw Granules) | Radiances, cloud-top temp, SST, precipitation (IMERG) | Global (polar/multi-sat) | Swath-based / 30 min (IMERG) | 250 m–1 km (imagery), 0.1° (IMERG) | Multi-decade | Yes (~3–4 h for NRT LANCE/IMERG) | HDF5, NetCDF4, GeoTIFF | Earthdata Search / Harmony REST API | Free Earthdata Login | NASA Open Data | High | Medium |
| **EUMETSAT Data Store (Meteosat IODC - Meteosat-9 @ 45.5°E)** | Satellite | SEVIRI 12 bands (VIS, HRV, IR, WV, cloud-top temp, AMVs) | Indian Ocean, Africa, Middle East, South Asia | 15 min full-disk | 1 km (HRV), 3 km (standard IR/WV) | Yes (Data Store archive) | Yes (NRT via Data Store / EUMETCast) | Native / NetCDF / GRIB | Data Store REST/OData API, EUMETCast | Free registration | EUMETSAT open with attribution | Medium–High | **High** (NIO coverage) |
| **JMA Himawari-8/9 (AHI @ 140.7°E)** | Satellite | 16 bands (VIS, NIR, IR, WV, cloud-top temp) | East Asia, Australia, Western Pacific | 10 min full-disk; 2.5 min target | 0.5–1 km (VIS/NIR), 2 km (IR/WV) | Yes (AWS / HimawariCloud) | Yes (~10–20 min on AWS) | HSD / NetCDF | AWS Open Data (`s3://noaa-himawari8`, `noaa-himawari9`) | **None** (AWS `--no-sign-request`) | Open / JMA attribution | Medium | Medium (WPAC/AUS; edge of Bay of Bengal) |
| **NOAA GOES-16/18/19 (ABI)** | Satellite | 16 spectral bands (VIS, NIR, IR, WV, derived L2) | Western Hemisphere (NATL/EPAC) | 10 min full-disk; 1–5 min mesoscale | 0.5–2 km | Yes (AWS archive) | Yes (minutes) | NetCDF4 | AWS Open Data (`s3://noaa-goes16`, `noaa-goes19`) | **None** | Public Domain (NOAA) | Medium | Low for NIO; High for NATL/EPAC |

### 3B. Weather & Atmospheric Data

| Source | Category | Variables | Coverage | Temporal Res. | Spatial Res. | Historical Archive | Near-Real-Time & Latency | Format | Access Method | Auth | Licensing | Complexity | VortiCast Suitability |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **NOAA GFS (NCEP / NOMADS / AWS)** | Atmospheric Forecast | Wind (u/v, pressure levels), MSLP, temp, RH, precip, SST | Global | 4×/day cycles (00/06/12/18Z); 1h steps to +120h, 3h to +384h | 0.25° × 0.25° (~28 km), 127 levels | Rolling ~30 days on AWS; longer on NCEI | Yes (~3.5–5.5 h after cycle) | GRIB2 | AWS S3 (`s3://noaa-gfs-pds`), NCEP NOMADS HTTP/GRIB filter | **None** | Public Domain | **Low–Medium** | **High** (Primary operational NWP) |
| **ERA5 (Copernicus CDS)** | Atmospheric Reanalysis | Wind, pressure, temp, humidity, SST, precip, shear | Global | Hourly | 0.25° × 0.25° (~31 km), 137 levels | 1940–present | Delayed (~5 days ERA5T; 2–3 mo final) | NetCDF, GRIB | `cdsapi` REST queue | Free CDS account + token | CC-BY-4.0 | Medium (async queue) | **High** (Primary historical ML training) |
| **ECMWF Open Data (IFS)** | Atmospheric Forecast | Wind, MSLP, geopotential, temp, humidity | Global | Operational cycles (00/12Z; 06/18Z partial) | 0.1° / 0.25° (HRES), 0.4° / 0.5° (ENS) | Short rolling window | Yes (real-time open release, *exact step lag unconfirmed*) | GRIB2 + `.index` | HTTP / `ecmwf-opendata` / cloud mirrors | **None** | CC-BY-4.0 | Medium | **High** (Benchmark NWP) |
| **IMD / RSMC New Delhi** | Operational Cyclone / Weather | NIO cyclone bulletins, track/intensity advisories, warnings | North Indian Ocean | 3–6 hourly during cyclones | Point / bulletin / GIS | Partial bulletins | Yes (operational advisories) | JSON, XML, PDF/text (*exact schema unconfirmed*) | `rsmcnewdelhi.imd.gov.in`, `api.imd.gov.in` | *Portal/API key terms unconfirmed* | Government / IMD attribution | Medium–High | **High** (NIO ground truth), Low clarity on API SLA |

### 3C. Oceanographic Data

| Source | Category | Variables | Coverage | Temporal Res. | Spatial Res. | Historical Archive | Near-Real-Time & Latency | Format | Access Method | Auth | Licensing | Complexity | VortiCast Suitability |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **NOAA OISST v2.1** | Oceanographic | Sea Surface Temperature (SST), SST anomaly | Global | Daily | 0.25° × 0.25° | 1981–present | Yes (~1–2 day lag) | NetCDF4 | HTTP, THREDDS, OPeNDAP | **None** | Public Domain | **Low** | **High** |
| **NOAA AOML TCHP** | Oceanographic | Tropical Cyclone Heat Potential ($D_{26}$, $\text{kJ}\cdot\text{cm}^{-2}$) | Global tropical oceans | Daily | 0.25° × 0.25° | Multi-year archive | Yes (daily operational) | NetCDF | ERDDAP, THREDDS | **None** | Public Domain | **Low** | **High** (Rapid intensification) |
| **Copernicus Marine Service (CMEMS)** | Oceanographic | SST, SSH/SLA, ocean currents (u/v), wave height, MLD | Global & regional | Hourly / Daily | 1/12° (~8 km) to 0.25° | Multi-decade reanalysis | Yes (daily/hourly forecast) | NetCDF4 | `copernicusmarine` API/CLI, WMS, OPeNDAP | Free registration | Open w/ attribution | Medium | **High** |
| **INCOIS (MoES)** | Oceanographic | Indian Ocean State Forecasts, regional ocean/wave data | Indian Ocean | Daily / Sub-daily (*exact SLA unconfirmed*) | Regional (*varies by product*) | Partial | Yes | NetCDF / Web (*unconfirmed API schema*) | LAS / THREDDS (`incois.gov.in`) | *Portal terms unconfirmed* | Government / MoES | Medium–High | Medium (NIO-specific) |

---

## 4. Variable-to-Cyclone-Relevance Mapping

| Variable | What It Measures | Why It Matters for Cyclone Analysis | Data Type | Usage Mode | Target VortiCast Component |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Satellite IR Brightness Temp** | Cloud-top temperature (10.3–12.5 µm) | Reveals convective symmetry, eyewall formation, and cloud-top cooling | Observational | Operational & Historical | Python (`ml/` feature extractor) & React (`CycloneMap` GIBS overlay) |
| **Water Vapour (WV) Imagery** | Upper-tropospheric moisture (6.5–7.1 µm) | Shows dry-air intrusion and mid-latitude trough interaction | Observational | Operational & Historical | Python (`ml/`) & React (`CycloneMap`) |
| **Atmospheric Motion Vectors (AMVs)** | Cloud/WV-tracked wind vectors | Captures environmental steering flow around the storm | Derived Observational | Operational & Historical | Python (`ml/` steering features) |
| **Sea Surface Temperature (SST)** | Upper-millimeter/bulk ocean temperature | Primary thermodynamic energy source (>26.5 °C threshold) | Observational / Reanalysis | Operational & Historical | Java metadata + Python (`ml/` & `ml-service/`) + React telemetry |
| **Ocean Heat Content (TCHP)** | Heat integrated above 26 °C isotherm ($\text{kJ}\cdot\text{cm}^{-2}$) | Distinguishes shallow warm layers from deep warm eddies driving rapid intensification | Derived Observational | Operational & Historical | Python (`ml/` & `ml-service/`) + Java analytics |
| **Deep-Layer Wind Shear (200–850 hPa)** | Vertical wind vector difference | High shear tilts and weakens cyclone cores; low shear permits intensification | Reanalysis / Forecast | Operational & Historical | Python (`ml/` & `ml-service/`) |
| **Mid-Level Humidity (500–700 hPa RH)** | Tropospheric moisture | Dry air suppresses convection; moist cores sustain intensification | Reanalysis / Forecast | Operational & Historical | Python (`ml/` & `ml-service/`) |
| **MSLP & 500 hPa Geopotential** | Surface pressure & mid-level steering ridge | Governs track steering (subtropical ridge) and pressure-wind balance | Reanalysis / Forecast | Operational & Historical | Python (`ml/` & `ml-service/`) |
| **Sea Surface Height (SSH/SLA) & Waves** | Altimetric sea level anomaly & wave height | Identifies warm-core eddies and coastal storm-surge hazard | Observational / Forecast | Operational & Historical | Java analytics + React hazard overlay |

> **Evaluation Caveat:** Acquiring these variables does **not** automatically improve model accuracy. Every new feature must undergo storm-aware temporal alignment, training/validation separation, and independent holdout evaluation against the existing `v1.0.0`/`v2.0.0` baselines before any model promotion.

---

## 5. Proposed Integration Architecture

```
External Data Providers (NOAA GFS / OISST / AOML TCHP / ERA5 / NASA GIBS / EUMETSAT)
        │
        ├──[Visual Tiles (WMTS)]──────────────────────────────────────────────► React Leaflet Map (Direct/Cached)
        │
        ▼
Java Spring Boot Data Integration Layer (`@Scheduled` + Manual Admin Trigger)
  ├─ Orchestration, Rate Limiting, Retries & Circuit Breaking
  ├─ Download Raw/Subset Files → File/Object Storage (checksum + atomic rename)
  └─ Register Provenance in PostgreSQL (`data_ingestion_runs`, `external_data_artifacts`)
        │
        ▼ (Java invokes Python preprocessing worker via REST / CLI job)
Python Scientific Preprocessing (`ml/` / `ml-service/`)
  ├─ Parse GRIB2 / NetCDF4 / HDF5 (`xarray`, `cfgrib`, `h5py`)
  └─ Extract Storm-Centered Environmental Covariates (SST, TCHP, 200-850 shear, RH)
        │
        ▼ (Validated JSON payload back to Java)
Java Persistence & APIs (`storm_environment_snapshots` in PostgreSQL)
  ├─ Stored alongside `storms` & `observations`
  ├─ Passed to `ml-service` during inference (when v3+ models are trained & promoted)
  └─ Exposed via `/api/v1/storms/{id}/analytics` & `/api/v1/predictions` → React Frontend
```

### Responsibility Split
- **Java Spring Boot:** Scheduling (`@Scheduled`), provider polling, HTTP/S3 download orchestration, exponential backoff retries, SHA-256 verification, duplicate suppression, circuit-breaking on provider outages, metadata/provenance persistence in PostgreSQL, and serving all REST APIs to React.
- **Python (`ml/` & `ml-service/`):** Exclusively scientific parsing (GRIB2/NetCDF4/HDF5), regridding/bilinear interpolation at `(lat, lon, timestamp)`, storm-centered feature extraction, model training, and FastAPI inference.
- **PostgreSQL:** Authoritative store for `storms`, `observations`, `predictions`, `data_ingestion_runs`, `external_data_artifacts` (file paths/URIs, SHA-256, bounding box, valid time), and extracted scalar/summary covariates (`storm_environment_snapshots`).
- **File / Object Storage:** Raw GRIB2/NetCDF/HDF5 files and satellite rasters **must NOT be stored as PostgreSQL `BYTEA`/BLOBs**. Store them on a mounted volume or S3-compatible object store with retention policies, keeping only metadata, URIs, and SHA-256 checksums in PostgreSQL.

### Reliability, Deduplication & Outage Handling
- **Duplicate Prevention:** Unique constraint on `(source_name, product_id, cycle_time_utc, valid_time_utc)` + SHA-256 checksum check before processing.
- **Retries & Outages:** Bounded exponential backoff (e.g., 3 retries per cycle) in Java; mark failed runs in `data_ingestion_runs` (`status = FAILED`, `error_summary`); fall back gracefully in `PredictionService` (e.g., kinematic-only model fallback or explicit provenance flag) if near-real-time environmental data is unavailable.

---

## 6. Storage, Security & Data Quality Requirements

- **Storage Sizing:** Full global GFS 0.25° cycles are large (hundreds of MB to GBs per cycle). Use **NOMADS GRIB filter** or **AWS `.idx` byte-range requests** to download only required variables/levels (e.g., 200/500/850 hPa winds, MSLP, RH) for tropical cyclone basins, keeping storage to tens of MB per cycle.
- **Security & Secrets:** Store provider credentials (`CDSAPI_KEY`, `CMEMS_USER`/`PASS`, `MOSDAC_TOKEN`, `IMD_API_KEY`) strictly in environment variables / Docker secrets—never in Git, frontend bundles, or logs. Keep `X-Internal-Token` (`VORTICAST_INTERNAL_IMPORT_TOKEN`) on all Java internal ingestion endpoints.
- **Provenance & Quality:** Every extracted environmental measurement must record `source_name`, `dataset_version`, `cycle_time_utc` (for forecasts), `valid_time_utc`, `spatial_resolution`, and `artifact_id` FK so `PredictionComparisonService` can explain whether a forecast changed due to new storm fixes, updated NWP/ocean fields, or a model version change.

---

## 7. Prioritized Integration Roadmap

1. **Tier 1 — Essential First Integrations (Phase 9.3.2–9.3.4):**
   - **NASA GIBS WMTS** in React `CycloneMap.tsx` (zero backend changes, zero auth, immediate visual IR/WV context).
   - **NOAA OISST v2.1 & AOML TCHP** (daily 0.25° NetCDF, no auth, public domain) — ideal first automated Java + Python pipeline to validate end-to-end artifact registration and storm-centered SST/OHC extraction.
   - **NOAA GFS 0.25° (AWS/NOMADS)** for operational atmospheric steering & shear.
   - **ERA5 (Copernicus CDS)** for historical 2023–present IBTrACS alignment and ML v3 feature engineering.
2. **Tier 2 — Valuable Future Integrations:**
   - **ECMWF Open Data (IFS)** as a second NWP benchmark.
   - **Copernicus Marine Service (CMEMS)** for higher-resolution (1/12°) SST/SSH/currents.
   - **EUMETSAT Meteosat IODC (Meteosat-9)** for 15-min Indian Ocean IR/WV imagery.
3. **Tier 3 — Research-Oriented / High-Complexity Integrations:**
   - **ISRO MOSDAC (INSAT-3D/3DR)** (requires institutional NRT approval + HDF5 swath handling).
   - **IMD RSMC New Delhi** advisory ingestion (requires confirming official API schema/SLA).
   - **JMA Himawari-8/9 & NOAA GOES ABI** raw radiance/CNN feature pipelines.

---

## 8. Risks, Limitations & Unresolved Questions

- **IMD & MOSDAC NRT Access:** Exact API schemas, rate limits, and NRT approval timelines for ISRO MOSDAC and IMD `api.imd.gov.in` require portal registration and cannot be verified without credentials.
- **Coordinate/Grid Alignment:** IBTrACS 3-hourly/6-hourly fixes must be interpolated or matched cleanly against daily ocean grids (OISST/TCHP) and 6-hourly/hourly atmospheric grids (GFS/ERA5) without introducing future data leakage during training.
- **Container Footprint:** Adding `cfgrib`/`eccodes` and `netCDF4` increases Python container image size; keep heavy scientific parsing isolated from the lightweight `ml-service` inference container or use a dedicated batch worker invoked by Java.

---

## 9. Official Documentation Links & References

- **ISRO MOSDAC:** `https://www.mosdac.gov.in/`
- **NASA GIBS API for Developers:** `https://wiki.earthdata.nasa.gov/display/GIBS/GIBS+API+for+Developers`
- **NOAA NODD / AWS Open Data (GOES, GFS, Himawari):** `https://www.noaa.gov/information-technology/open-data-dissemination`
- **EUMETSAT Meteosat IODC & Data Store:** `https://www.eumetsat.int/`
- **Copernicus Climate Data Store (ERA5 & `cdsapi`):** `https://cds.climate.copernicus.eu/`
- **ECMWF Open Data:** `https://www.ecmwf.int/en/forecasts/datasets/open-data`
- **IMD RSMC New Delhi & API Portal:** `https://rsmcnewdelhi.imd.gov.in/` | `https://api.imd.gov.in/`
- **Copernicus Marine Service (CMEMS):** `https://marine.copernicus.eu/`
- **NOAA AOML Tropical Cyclone Heat Potential:** `https://www.aoml.noaa.gov/phod/cyclone/data/`
- **NOAA OISST v2.1 (NCEI):** `https://www.ncei.noaa.gov/products/optimum-interpolation-sst`
