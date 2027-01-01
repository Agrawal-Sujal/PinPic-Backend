-- Sync, cluster, photo, and idempotency integrity constraints & indexes

-- 1. Idempotency columns for offline creates (prevents duplicate rows on push retries)
ALTER TABLE clusters
    ADD COLUMN IF NOT EXISTS created_device_id VARCHAR(64),
    ADD COLUMN IF NOT EXISTS client_local_id VARCHAR(64);

ALTER TABLE photos
    ADD COLUMN IF NOT EXISTS created_device_id VARCHAR(64),
    ADD COLUMN IF NOT EXISTS client_local_id VARCHAR(64);

CREATE UNIQUE INDEX IF NOT EXISTS uq_clusters_user_device_local_id
    ON clusters (user_id, created_device_id, client_local_id)
    WHERE created_device_id IS NOT NULL AND client_local_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_photos_user_device_local_id
    ON photos (user_id, created_device_id, client_local_id)
    WHERE created_device_id IS NOT NULL AND client_local_id IS NOT NULL;

-- 2. Normalize any pre-existing inconsistent cluster counts before adding CHECK constraints
UPDATE clusters c
SET
    public_photo_count = sub.pub_cnt,
    private_photo_count = sub.priv_cnt,
    photo_count = sub.pub_cnt + sub.priv_cnt,
    visibility = CASE WHEN sub.pub_cnt > 0 THEN 'PUBLIC' ELSE 'PRIVATE' END
FROM (
    SELECT
        cl.cluster_id,
        COUNT(p.photo_id) FILTER (WHERE p.visibility = 'PUBLIC')::int AS pub_cnt,
        COUNT(p.photo_id) FILTER (WHERE p.visibility = 'PRIVATE')::int AS priv_cnt
    FROM clusters cl
    LEFT JOIN photos p
        ON p.cluster_id = cl.cluster_id
        AND p.user_id = cl.user_id
        AND p.deleted_at IS NULL
    GROUP BY cl.cluster_id
) sub
WHERE c.cluster_id = sub.cluster_id
  AND (
      c.public_photo_count IS DISTINCT FROM sub.pub_cnt
      OR c.private_photo_count IS DISTINCT FROM sub.priv_cnt
      OR c.photo_count IS DISTINCT FROM (sub.pub_cnt + sub.priv_cnt)
  );

-- 3. Soft-delete any pre-existing active empty clusters
UPDATE clusters
SET deleted_at = COALESCE(updated_at, NOW() AT TIME ZONE 'UTC'),
    thumbnail_photo_id = NULL,
    visibility = 'PRIVATE'
WHERE deleted_at IS NULL
  AND photo_count = 0;

-- 4. CHECK constraints for cluster counts & coordinate ranges
ALTER TABLE clusters
    DROP CONSTRAINT IF EXISTS chk_clusters_counts_non_negative,
    ADD CONSTRAINT chk_clusters_counts_non_negative
        CHECK (
            photo_count >= 0
            AND public_photo_count >= 0
            AND private_photo_count >= 0
            AND photo_count = public_photo_count + private_photo_count
        );

ALTER TABLE clusters
    DROP CONSTRAINT IF EXISTS chk_clusters_visibility,
    ADD CONSTRAINT chk_clusters_visibility
        CHECK (visibility IN ('PRIVATE', 'PUBLIC'));

ALTER TABLE photos
    DROP CONSTRAINT IF EXISTS chk_photos_visibility,
    ADD CONSTRAINT chk_photos_visibility
        CHECK (visibility IN ('PRIVATE', 'PUBLIC'));

ALTER TABLE clusters
    DROP CONSTRAINT IF EXISTS chk_clusters_lat_lon_range,
    ADD CONSTRAINT chk_clusters_lat_lon_range
        CHECK (
            (latitude IS NULL OR (latitude >= -90 AND latitude <= 90))
            AND (longitude IS NULL OR (longitude >= -180 AND longitude <= 180))
        );

ALTER TABLE photos
    DROP CONSTRAINT IF EXISTS chk_photos_lat_lon_range,
    ADD CONSTRAINT chk_photos_lat_lon_range
        CHECK (
            (latitude IS NULL OR (latitude >= -90 AND latitude <= 90))
            AND (longitude IS NULL OR (longitude >= -180 AND longitude <= 180))
        );

-- 5. Missing indexes for FK lookups & hot queries
CREATE INDEX IF NOT EXISTS idx_clusters_thumbnail_photo_id
    ON clusters (thumbnail_photo_id)
    WHERE thumbnail_photo_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_clusters_user_visibility_active
    ON clusters (user_id, visibility)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_photos_user_visibility_active
    ON photos (user_id, visibility)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_photos_cluster_user_active
    ON photos (cluster_id, user_id)
    WHERE deleted_at IS NULL AND cluster_id IS NOT NULL;

-- 6. Guard revision trigger so identical no-op updates do not bump global_sync_seq
CREATE OR REPLACE FUNCTION set_sync_revision()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'UPDATE' AND ROW(OLD.*) IS NOT DISTINCT FROM ROW(NEW.*) THEN
        RETURN NEW;
    END IF;
    NEW.revision := nextval('global_sync_seq');
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
