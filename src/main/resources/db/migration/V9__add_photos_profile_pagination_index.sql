CREATE INDEX IF NOT EXISTS idx_photos_user_visible_timeline
    ON photos (user_id, visibility, (COALESCE(taken_at, uploaded_at)) DESC, photo_id DESC)
    WHERE deleted_at IS NULL;
