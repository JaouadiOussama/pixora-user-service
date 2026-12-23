-- When the profile last changed (PIXO-156). NULL until the first change; not part of the API.
ALTER TABLE profile
    ADD COLUMN updated_at timestamptz;
