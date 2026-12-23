-- Where a satellite image came from, and when the satellite took it (unknown for uploads).
ALTER TABLE satellite_images ADD COLUMN source VARCHAR(64) NOT NULL DEFAULT 'UPLOAD';
ALTER TABLE satellite_images ADD COLUMN captured_at_utc TIMESTAMPTZ;

-- The live feed may send the same satellite pass twice. Uploads have no capture time, so they are not limited.
CREATE UNIQUE INDEX ux_satellite_images_pass ON satellite_images(storm_id, source, captured_at_utc);
