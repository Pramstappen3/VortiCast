-- Wind estimated from one image alone. Later passes over the same storm are averaged with it.
ALTER TABLE satellite_analysis_records ADD COLUMN estimated_wind_kts DOUBLE PRECISION;
