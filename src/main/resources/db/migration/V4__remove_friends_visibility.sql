-- Remove FRIENDS visibility option and friend_photo_count column.
-- Existing FRIENDS photos/clusters are converted to PRIVATE so nothing becomes unexpectedly public.

UPDATE photos
SET visibility = 'PRIVATE'
WHERE visibility = 'FRIENDS';

UPDATE clusters
SET private_photo_count = COALESCE(private_photo_count, 0) + COALESCE(friend_photo_count, 0),
    visibility = CASE
        WHEN COALESCE(public_photo_count, 0) > 0 THEN 'PUBLIC'
        ELSE 'PRIVATE'
    END
WHERE COALESCE(friend_photo_count, 0) > 0
   OR visibility = 'FRIENDS';

ALTER TABLE clusters DROP COLUMN IF EXISTS friend_photo_count;
