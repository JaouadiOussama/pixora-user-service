-- The hourly cleanup's two queries (ADR-0030 section 6). Partial, so the CURRENT photos whose raw
-- file is already gone, which stay for good, are in neither index.
CREATE INDEX profile_photo_unused_created_at_idx ON profile_photo (created_at)
    WHERE status <> 'CURRENT';

CREATE INDEX profile_photo_current_raw_created_at_idx ON profile_photo (created_at)
    WHERE status = 'CURRENT' AND raw_deleted_at IS NULL;
