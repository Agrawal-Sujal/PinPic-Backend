-- Add unique constraints, foreign keys, and widen users.picture_url to 1024 characters.

ALTER TABLE users
    ALTER COLUMN picture_url TYPE VARCHAR(1024);

CREATE UNIQUE INDEX IF NOT EXISTS uq_users_email_lower
    ON users (LOWER(email))
    WHERE email IS NOT NULL;

ALTER TABLE users
    ADD CONSTRAINT uq_users_username UNIQUE (username);

ALTER TABLE followers
    ADD CONSTRAINT uq_followers_pair UNIQUE (follower_id, following_id),
    ADD CONSTRAINT chk_followers_not_self CHECK (follower_id <> following_id);

ALTER TABLE followers
    ADD CONSTRAINT fk_followers_follower_id FOREIGN KEY (follower_id) REFERENCES users (id) ON DELETE CASCADE,
    ADD CONSTRAINT fk_followers_following_id FOREIGN KEY (following_id) REFERENCES users (id) ON DELETE CASCADE;

ALTER TABLE devices
    ADD CONSTRAINT fk_devices_user_id FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;

ALTER TABLE clusters
    ADD CONSTRAINT fk_clusters_user_id FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    ADD CONSTRAINT fk_clusters_thumbnail_photo_id FOREIGN KEY (thumbnail_photo_id) REFERENCES photos (photo_id) ON DELETE SET NULL;

ALTER TABLE photos
    ADD CONSTRAINT fk_photos_user_id FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    ADD CONSTRAINT fk_photos_cluster_id FOREIGN KEY (cluster_id) REFERENCES clusters (cluster_id) ON DELETE SET NULL;
