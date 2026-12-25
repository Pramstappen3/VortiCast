-- Wind from the storm's whole series of passes, and the strength group that follows from it.
ALTER TABLE satellite_analysis_records
    ADD COLUMN storm_wind_kts DOUBLE PRECISION,
    ADD COLUMN strength_group VARCHAR(32),
    ADD COLUMN group_confidence DOUBLE PRECISION;
