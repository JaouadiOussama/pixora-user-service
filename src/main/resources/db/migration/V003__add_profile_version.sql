-- Optimistic locking: the version is served as the profile's ETag (conventions 4.6).
ALTER TABLE profile
    ADD COLUMN version bigint NOT NULL DEFAULT 0;
