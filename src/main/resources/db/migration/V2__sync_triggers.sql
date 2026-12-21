-- Delta sync monotonic global revision sequence + triggers

CREATE SEQUENCE IF NOT EXISTS global_sync_seq START WITH 1;

CREATE OR REPLACE FUNCTION set_sync_revision()
RETURNS TRIGGER AS $$
BEGIN
    NEW.revision := nextval('global_sync_seq');
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_photos_sync_revision ON photos;
CREATE TRIGGER trg_photos_sync_revision
    BEFORE INSERT OR UPDATE ON photos
    FOR EACH ROW EXECUTE FUNCTION set_sync_revision();

DROP TRIGGER IF EXISTS trg_clusters_sync_revision ON clusters;
CREATE TRIGGER trg_clusters_sync_revision
    BEFORE INSERT OR UPDATE ON clusters
    FOR EACH ROW EXECUTE FUNCTION set_sync_revision();
