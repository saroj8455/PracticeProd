# memory.md: Project state (update after every step)

> Short and current. Newest session log entry goes on top. If this file and the code disagree, the code wins:
> fix this file.

## Current state
- **Phase 0** ✅ · **Phase 1** (git + Docker infra) ✅ · **Phase 2** (backend skeleton) ✅ pushed · **Phase 3** (seed data) ✅ + **pgAdmin** added: built, verified, reviewed and pushed 2026-12-20
- Core stack runs: postgres, redis, kafka (KRaft), kafka-ui, prometheus, grafana: all healthy, all from `.env`
- Timezone **IST (Asia/Kolkata)** verified in Postgres (`show timezone`), container `date`, Kafka JVM
- Backend runs in compose (`backend` service, healthy): `/api/ping` returns IST time, readiness has db+redis UP, Prometheus target `backend` is UP, Grafana dashboard has data
- Backend: Spring Boot 3.5.16, 9 entities matching Flyway V1 (naive base schema), `GlobalExceptionHandler` (ProblemDetail), `DefaultTimeZoneListener`, 4 passing Testcontainers tests
- Git: `main` pushed to public GitHub repo **https://github.com/saroj8455/PracticeProd**
- DB is seeded (defaults): 1M orders (skewed: customer 1 has 21,647), 2.5M order_items, 949,863 payments, 100k customers, 100,001 users (incl. admin@example.com), 50k products (1 KB description), 1,220 categories (3 levels), 500k audit_log; ~700 MB; seed takes 38 s
- Problems done: **0 / 200**

## Next step
**Phase 4: load testing & profiling tools** (k6 smoke script via Docker, optional k6 → Prometheus, JMX/VisualVM access). Wait for "go".

## Decisions made (don't re-discuss)
| Date | Decision |
|---|---|
| 2026-12-20 | Spring Boot **3.5.x** + Java 21 (as the guide says), Maven **wrapper** (no global Maven) |
| 2026-12-20 | Single root `.env` for all config; Spring imports `../.env[.properties]` for IDE runs |
| 2026-12-20 | Kafka in **KRaft** mode (`apache/kafka`), + Kafka UI on 8090 |
| 2026-12-20 | Actuator on a separate port **8081** |
| 2026-12-20 | One package per problem (`problems/pNNN`), endpoints `/api/problems/pNNN/**` |
| 2026-12-20 | Branches `pNNN-<slug>-broken` → `pNNN-<slug>-fixed`; never merged into `main` |
| 2026-12-20 | Extra infra (Mongo, Rabbit, WireMock, Toxiproxy, Zipkin, Loki, Nginx) added later as compose **profiles** |
| 2026-12-20 | Postgres 17, Redis 7.4, Flyway migrations, Angular latest (standalone + signals) |
| 2026-12-20 | **Timezone IST (`Asia/Kolkata`)** for all containers, DB, JVMs and Grafana (user request) |
| 2026-12-20 | Images pinned: postgres 17-alpine, redis 7.4-alpine, apache/kafka 3.9.1, kafbat/kafka-ui v1.2.0 (Docker Hub; ghcr pull hung), prometheus v3.5.0, grafana 12.1.0 |
| 2026-12-20 | `prometheus.yml.tmpl` is rendered with sed at container start (Prometheus has no env support) |
| 2026-12-20 | **Frontend: Angular 17 strictly + Angular Material (responsive layout) + Bootstrap utilities only** (user rule) |
| 2026-12-20 | Spring Boot **3.5.16** (start.spring.io only offers 4.x now, so the pom is written by hand; guide snippets are Boot 3 / Jackson 2) |
| 2026-12-20 | Base schema is **deliberately naive** (no secondary indexes, no unique email, no @Version, IDENTITY ids): problems add those |
| 2026-12-20 | `spring.cache.type=none` and `open-in-view=false` on main; problems switch things on/off on their branches |
| 2026-12-20 | User reviews before each commit: **never commit/push without approval** |
| 2026-12-20 | Seed = plain SQL run by a one-shot compose service `seed` (profile `tools`), not Flyway (tests must stay empty). Truncates first; fixed `setseed` for repeatable data; FK triggers off during seed (`session_replication_role=replica`, 244 s → 38 s) + orphan check at the end |
| 2026-12-20 | **pgAdmin 9.20** in the core stack on :5050 (user request). Server + pgpass generated from `.env` by `infra/pgadmin/entrypoint.sh`; re-imported on every start |
| 2026-12-20 | `.gitattributes` forces LF (CRLF breaks shell scripts and mvnw in containers) |

## Gotchas
- Git Bash rewrites `/opt/...` paths in `docker exec` commands: prefix them with `MSYS_NO_PATHCONV=1`.
- `.env` can't be `source`d in bash (unquoted spaces in `JAVA_TOOL_OPTIONS`). Don't quote values either:
  Spring's `.env[.properties]` import would keep the quotes. Read values with `grep`, or use `docker compose config`.

- System `JAVA_HOME` = JDK 17, so `./mvnw` fails with "release version 21 not supported". Export JAVA_HOME to the Temurin 21 path first (see AGENT.md rule 3).
- Tests never call `main()`: anything that must run on every boot goes in `META-INF/spring.factories` (like `DefaultTimeZoneListener`).
- Windows' JVM zone id is `Asia/Calcutta`; we force `Asia/Kolkata` from `TZ`.

- `docker compose run --rm seed` **wipes** all base tables. Rerun it after any problem that changes data, to get back to the same baseline.

- pgAdmin 9 resolves `PassFile` **relative to the user's storage dir** (`/var/lib/pgadmin/storage/<email @→_>/`), not as an absolute path. Absolute path → "fe_sendauth: no password supplied".

## Environment facts
- Windows 11, VS Code, Git Bash + PowerShell. Docker 29 + Compose v5 running.
- Java 21.0.13 Temurin ✅ · Node 26 ✅ · Angular CLI installed ✅ · Maven ❌ (use wrapper)

## Open questions
- (none)

## Session log
- **2026-12-20**: Added pgAdmin (user asked for browser access to the DB). Verified through its API: login OK, server connects without a prompt, sees `practiceprod`.
- **2026-12-20**: Phase 3 built, reviewed and pushed: `scripts/seed/seed.sql` + `run-seed.sh`, compose `seed` service, `SEED_AUDIT_LOGS`/`SEED_RANDOM` in env.
  First full run 244 s; disabling FK triggers brought it to 38 s. Verified repeatability, IST timestamps, no orphans.
- **2026-12-20**: Phase 2 built, reviewed by the user, committed and pushed. Hand-written pom (Boot 3.5.16), application.yml from env, Flyway V1, entities and repos,
  ProblemDetail handler, ping, Dockerfile (layered, non-root, 305 MB), compose `backend` service. Tests caught 2 bugs (TZ in tests, 404→500), both fixed.
  Recorded the frontend rule: Angular 17 + Material + Bootstrap utilities.
- **2026-12-20**: Phase 1 done. Switched TZ to IST, wrote `docker-compose.yml`, Prometheus template, Grafana provisioning and dashboard,
  `.gitattributes`. Verified health, a Kafka produce/consume round-trip, Redis policy, the Grafana datasource and IST. git init, created the public GitHub repo, pushed.
- **2026-12-20**: Read the 200-problem guide and tracker. Created docs (`docs/00–06`), copied the guide and tracker to
  `docs/reference/`, created `.env`, `.env.example`, `.gitignore`, `AGENT.md`, `CLAUDE.md`, `memory.md`, `README.md`.
  No code written (user asked for docs first).
