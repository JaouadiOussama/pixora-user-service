-- The profile's current photo (ADR-0030). NULL: the user has none.
-- NOT VALID leaves the foreign key check to V010. The two indexes are built in this transaction,
-- so profile stays locked while they build: fine while the tables are small.
ALTER TABLE profile
    ADD COLUMN photo_id uuid,
    ADD CONSTRAINT profile_photo_id_fkey
        FOREIGN KEY (photo_id) REFERENCES profile_photo (id) NOT VALID;

-- Covers the foreign key; a photo belongs to one profile. Partial, so photo_id isn't a key column:
-- a save must not block the foreign key checks of rows that reference the profile.
CREATE UNIQUE INDEX profile_photo_id_idx ON profile (photo_id) WHERE photo_id IS NOT NULL;

-- The database allows one current photo per user.
CREATE UNIQUE INDEX profile_photo_current_profile_id_idx ON profile_photo (profile_id)
    WHERE status = 'CURRENT';
