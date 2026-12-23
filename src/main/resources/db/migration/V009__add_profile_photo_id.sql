-- The profile's current photo (ADR-0030). NULL: the user has none.
-- NOT VALID leaves the existing rows to V010, so no full scan runs while writes are blocked.
ALTER TABLE profile
    ADD COLUMN photo_id uuid,
    ADD CONSTRAINT profile_photo_id_fkey
        FOREIGN KEY (photo_id) REFERENCES profile_photo (id) NOT VALID;

-- Covers the foreign key; a photo belongs to one profile.
CREATE UNIQUE INDEX profile_photo_id_idx ON profile (photo_id);

-- The database allows one current photo per user.
CREATE UNIQUE INDEX profile_photo_current_profile_id_idx ON profile_photo (profile_id)
    WHERE status = 'CURRENT';
