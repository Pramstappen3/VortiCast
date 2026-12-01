-- ==============================================================================
-- VortiCast PostgreSQL 16 Schema (Flyway V3__prediction_intensity_provenance.sql)
-- Adds nullable intensity model provenance columns to predictions.
-- Rollback strategy: ALTER TABLE predictions DROP COLUMN IF EXISTS intensity_model_name, DROP COLUMN IF EXISTS intensity_model_version;
-- ==============================================================================

ALTER TABLE predictions
    ADD COLUMN IF NOT EXISTS intensity_model_name VARCHAR(64),
    ADD COLUMN IF NOT EXISTS intensity_model_version VARCHAR(32);

