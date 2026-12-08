-- The id is the Keycloak subject (ADR-0026): the service never generates it.
CREATE TABLE profile (
    id         uuid        PRIMARY KEY,
    username   text        NOT NULL UNIQUE,
    email      text        NOT NULL,
    created_at timestamptz NOT NULL
);
