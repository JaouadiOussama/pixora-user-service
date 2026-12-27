# pixora-user-service

Owns user profiles (created on the first authenticated request) and the follow graph, in its own `user` database.

The rules for all Pixora repositories live in the hub (https://github.com/JaouadiOussama/pixora), checked out next to this repository. This file holds what is specific to this one.

## Before you code

- Read, in the hub: `docs/architecture.md` (what this service owns and the cross-cutting rules), `docs/authentication.md` (how the JWT reaches this service) and `docs/events.md`.
- Code follows `docs/conventions.md` and `docs/engineering-guidelines.md`; the spring-backend and postgres-flyway skills are the working checklist.
- The API and the events are defined first in the hub's `contracts/` (`openapi/user-service.yaml`; the AsyncAPI files for events come with the first event). Implement what is merged there.

## Commands

| What                      | Command                                                                  |
| ------------------------- | ------------------------------------------------------------------------ |
| Format                    | `./mvnw spotless:apply`                                                  |
| Fast tests (unit, slices) | `./mvnw test`                                                            |
| Everything CI runs        | `./mvnw verify` (needs Docker: Testcontainers starts the infrastructure) |
| Build the image           | `docker build -t pixora-user-service:local .`                            |
| Run locally               | `./mvnw spring-boot:run` with PostgreSQL and S3 storage (see below)      |

Running locally needs PostgreSQL, S3 storage and `S3_SECRET_KEY`, which has no default: the service does not start without it. The hub's Compose stack has both: fill `compose/.env` (hub `compose/README.md`), run `docker compose up -d postgres keycloak s3-init` there, then start the service with:

- `DATABASE_URL=jdbc:postgresql://localhost:5432/pixora_user`, `DATABASE_USER=pixora_user`, and `DATABASE_PASSWORD` set to `PIXORA_USER_DB_PASSWORD` from `.env`;
- `S3_SECRET_KEY` set to `S3_USER_SERVICE_SECRET_KEY` from `.env`.

The other defaults match that stack. The service listens on `8080`.

## This repository

- Root package `io.github.jaouadioussama.pixora.user`. Features: `profile/`, `photo/`, `follow/`; plus `outbox/` and `config/`. `outbox/` doesn't exist yet.
- Database `user`: Flyway migrations in `src/main/resources/db/migration` (`V<NNN>__<what>.sql`, the next free number).
- Public API: `/api/v1/users/...` and `/api/v1/me/...` at the gateway, served here as `/v1/users/...`.
- Produces: `UserProfileCreated`, `UserProfileUpdated`, `UserFollowed`, `UserUnfollowed`. Consumes: nothing.
- The image is built by the `Dockerfile` (non-root, no configuration baked in); CI scans it with Trivy.

## Rules

1. **Test first.** Every change comes with a test that fails without it; a bug fix starts with a test that reproduces the bug.
2. **Events go through the outbox**, written in the same transaction as the change. Nothing in a feature calls `KafkaTemplate`.
3. **A migration on `main` is never edited.** Fix forward with a new one.
4. **The service checks access itself:** the user is the JWT's subject, and every endpoint checks the caller may act on this resource.
5. **No secrets** in code, config files, tests or logs. Configuration comes from environment variables.

## Lessons

<!-- finalize-task adds one line per mistake made twice in this repo: the rule, then the two PRs. -->

- Before handing over, remove each rule of your change once and check that its own test fails: build the input so that no other check can refuse it first. (#30, #33)
- A test of an output image checks its colours, not only its size: an all-black output must fail it. (#33, #37)
