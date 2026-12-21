-- Phase: Role-Based Authentication, Satellite Image Management, AI Analysis, and Admin Audit Logs

CREATE TABLE IF NOT EXISTS user_accounts (
    id SERIAL PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password_hash VARCHAR(128) NOT NULL,
    role VARCHAR(16) NOT NULL CHECK (role IN ('USER', 'ADMIN')),
    display_name VARCHAR(128),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS auth_sessions (
    id SERIAL PRIMARY KEY,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    user_id INTEGER NOT NULL REFERENCES user_accounts(id) ON DELETE CASCADE,
    expires_at_utc TIMESTAMPTZ NOT NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS ix_auth_sessions_user_id ON auth_sessions(user_id);

CREATE TABLE IF NOT EXISTS satellite_images (
    id SERIAL PRIMARY KEY,
    storm_id INTEGER NOT NULL REFERENCES storms(id) ON DELETE CASCADE,
    original_filename VARCHAR(255) NOT NULL,
    stored_path VARCHAR(512) NOT NULL,
    content_type VARCHAR(64) NOT NULL,
    file_size_bytes BIGINT NOT NULL,
    sha256_checksum VARCHAR(64) NOT NULL,
    uploaded_by INTEGER REFERENCES user_accounts(id) ON DELETE SET NULL,
    uploaded_at_utc TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS ix_satellite_images_storm_id ON satellite_images(storm_id);

CREATE TABLE IF NOT EXISTS satellite_analysis_records (
    id SERIAL PRIMARY KEY,
    satellite_image_id INTEGER NOT NULL REFERENCES satellite_images(id) ON DELETE CASCADE,
    storm_id INTEGER NOT NULL REFERENCES storms(id) ON DELETE CASCADE,
    status VARCHAR(32) NOT NULL CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED')),
    predicted_t_number VARCHAR(16),
    confidence_score DOUBLE PRECISION,
    model_name VARCHAR(64),
    model_version VARCHAR(32),
    error_message TEXT,
    requested_by INTEGER REFERENCES user_accounts(id) ON DELETE SET NULL,
    created_at_utc TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at_utc TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS ix_satellite_analysis_image_id ON satellite_analysis_records(satellite_image_id);
CREATE INDEX IF NOT EXISTS ix_satellite_analysis_storm_id ON satellite_analysis_records(storm_id);

CREATE TABLE IF NOT EXISTS admin_audit_logs (
    id SERIAL PRIMARY KEY,
    actor_user_id INTEGER REFERENCES user_accounts(id) ON DELETE SET NULL,
    actor_username VARCHAR(64) NOT NULL,
    action VARCHAR(64) NOT NULL,
    target_type VARCHAR(64) NOT NULL,
    target_id VARCHAR(64),
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at_utc TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS ix_admin_audit_logs_created_at ON admin_audit_logs(created_at_utc);
