-- The caps of ADR-0029, in code points: 10 x the limit the service checks. A NULL passes.
-- NOT VALID leaves the existing rows to V005, so no full scan runs while writes are blocked.
ALTER TABLE profile
    ADD CONSTRAINT profile_display_name_length_check
        CHECK (char_length(display_name) BETWEEN 1 AND 500) NOT VALID,
    ADD CONSTRAINT profile_bio_length_check
        CHECK (char_length(bio) BETWEEN 1 AND 1500) NOT VALID;
