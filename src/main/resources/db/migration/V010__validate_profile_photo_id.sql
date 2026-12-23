-- Checks the rows written before V009, without blocking writes.
ALTER TABLE profile VALIDATE CONSTRAINT profile_photo_id_fkey;
