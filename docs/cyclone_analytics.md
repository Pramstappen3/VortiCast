# VortiCast Cyclone Analytics & Historical Trend Analysis

## Architecture
All historical analytics are computed read-only in Java Spring Boot (`HistoricalAnalyticsService` + `StormAnalysisService`) directly from PostgreSQL `storms` and `observations` tables and exposed via `AnalyticsController` (`/api/v1/analytics/*`).

## API Endpoints
- `GET /api/v1/analytics/overview` — Total cyclones, observations, sufficient-observation counts (`>= 2`), UTC time range, and min/max/avg wind (`knots`).
- `GET /api/v1/analytics/cyclones/frequency` — Yearly and monthly cyclone distribution grouped by UTC start timestamp.
- `GET /api/v1/analytics/cyclones/intensity?limit=50` — Global and per-storm wind/pressure summaries.
- `GET /api/v1/analytics/cyclones/{stormId}` — Individual storm track, duration, and intensity analytics.
- `GET /api/v1/analytics/cyclones/compare?ids=1,2` — Multi-cyclone comparison (geodesic track displacement, duration, max/avg wind, min pressure).

## Data Quality & Scientific Limitations
- **Missing Values:** Missing wind or pressure measurements remain `null` (displayed as `N/A`) and are excluded from averages—never treated as `0`.
- **Coordinate Validation:** Coordinates outside `[-90, 90]` latitude or `[-180, 180]` longitude are excluded from Haversine track distance calculations.
- **Wind Conventions:** IBTrACS `WMO_WIND` values may reflect different agency averaging periods (1-min vs 10-min sustained wind).
- **Dataset Coverage:** Statistics reflect only the stored historical records in PostgreSQL and do not represent long-term climatological trends.

