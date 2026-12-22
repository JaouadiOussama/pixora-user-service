-- Checks the rows written before V004, without blocking writes (ADR-0029).
ALTER TABLE profile VALIDATE CONSTRAINT profile_display_name_length_check;
ALTER TABLE profile VALIDATE CONSTRAINT profile_bio_length_check;
