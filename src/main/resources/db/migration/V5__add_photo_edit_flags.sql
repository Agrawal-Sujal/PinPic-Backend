-- Track user-edited photo metadata (location and taken date/time) and preserve original values.

ALTER TABLE photos
    ADD COLUMN IF NOT EXISTS is_location_edited BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS is_date_edited BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS original_latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS original_longitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS original_location_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS original_taken_at TIMESTAMP;
