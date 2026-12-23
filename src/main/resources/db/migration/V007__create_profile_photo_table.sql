-- One row per profile photo upload (ADR-0030). The id is the photoId, a UUIDv7.
CREATE TABLE profile_photo (
    id             uuid        PRIMARY KEY,
    profile_id     uuid        NOT NULL REFERENCES profile (id),
    status         text        NOT NULL
        CONSTRAINT profile_photo_status_check CHECK (status IN ('PENDING', 'CURRENT', 'RETIRED')),
    created_at     timestamptz NOT NULL,
    updated_at     timestamptz NOT NULL,
    -- When cleanup deleted the raw file of a CURRENT photo (ADR-0030 section 6).
    raw_deleted_at timestamptz
);

-- Counts a user's uploads of the last hour, and covers the foreign key.
CREATE INDEX profile_photo_profile_id_created_at_idx ON profile_photo (profile_id, created_at);
