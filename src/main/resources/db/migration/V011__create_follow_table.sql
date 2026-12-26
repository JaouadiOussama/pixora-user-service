-- One row per follow. The pair is the key, so following twice stores one row.
CREATE TABLE follow (
    follower_id uuid        NOT NULL REFERENCES profile (id),
    followed_id uuid        NOT NULL REFERENCES profile (id),
    created_at  timestamptz NOT NULL,
    PRIMARY KEY (follower_id, followed_id),
    CONSTRAINT follow_not_self_check CHECK (follower_id <> followed_id)
);

-- Covers the foreign key; the primary key covers follower_id.
CREATE INDEX follow_followed_id_idx ON follow (followed_id);
