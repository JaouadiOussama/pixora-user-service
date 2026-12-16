-- Empty until the profile can be edited; the edit story adds the length rules.
ALTER TABLE profile
    ADD COLUMN display_name text,
    ADD COLUMN bio          text;
