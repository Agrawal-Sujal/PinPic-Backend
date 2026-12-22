-- Replace s3_key with permanent public photo_url and drop redundant is_deleted flag
-- Photos now match clusters: deleted status is determined solely by deleted_at IS NOT NULL.

ALTER TABLE photos ADD COLUMN photo_url VARCHAR(1024);

-- Backfill deleted_at for any legacy rows marked is_deleted = true before dropping is_deleted
UPDATE photos
SET deleted_at = COALESCE(deleted_at, edited_at, uploaded_at, NOW())
WHERE is_deleted = TRUE AND deleted_at IS NULL;

-- Optional: backfill photo_url for existing rows before dropping s3_key:
-- UPDATE photos
-- SET photo_url = 'https://<AWS_S3_BUCKET>.s3.<AWS_REGION>.amazonaws.com/' || s3_key
-- WHERE s3_key IS NOT NULL AND photo_url IS NULL;

ALTER TABLE photos DROP COLUMN s3_key;
ALTER TABLE photos DROP COLUMN is_deleted;
