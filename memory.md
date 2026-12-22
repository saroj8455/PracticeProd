# memory.md: Project state (update after every step)

> Short and current. Newest session log entry goes on top. If this file and the code disagree, the code wins:
> fix this file.

## Current state
- **Phase 0** ✅ · **Phase 1** (git + Docker infra) ✅ · **Phase 2** (backend skeleton) ✅ pushed · **Phase 3** (seed + pgAdmin) ✅ pushed · **Phase 5** (frontend, done BEFORE Phase 4 at the user's request) ✅ pushed · **Phase 4** (k6, Grafana load dashboard, profiling mode) ✅ pushed
- Core stack runs: postgres, redis, kafka (KRaft), kafka-ui, prometheus, grafana: all healthy, all from `.env`
- Timezone **IST (Asia/Kolkata)** verified in Postgres (`show timezone`), container `date`, Kafka JVM
- Backend runs in compose (`backend` service, healthy): `/api/ping` returns IST time, readiness has db+redis UP, Prometheus target `backend` is UP, Grafana dashboard has data
- Backend: Spring Boot 3.5.16, 9 entities matching Flyway V1 (naive base schema), `GlobalExceptionHandler` (ProblemDetail), `DefaultTimeZoneListener`, 4 passing Testcontainers tests
- Git: `main` pushed to public GitHub repo **https://github.com/saroj8455/PracticeProd**
- DB is seeded (defaults): 1M orders (skewed: customer 1 has 21,647), 2.5M order_items, 949,863 payments, 100k customers, 100,001 users (incl. admin@example.com), 50k products (1 KB description), 1,220 categories (3 levels), 500k audit_log; ~700 MB; seed takes 38 s
- Frontend live at http://localhost:4200 (Angular 17.3 + Material 17.3 + Bootstrap 5.3 utilities), Nginx proxies `/api`. Read API: `/api/orders`, `/api/orders/{id}`, `/api/dashboard/stats`
- Tests: backend 11 (Testcontainers), frontend 25 unit (Karma in Docker), `scripts/e2e` UI smoke 81/81 (desktop + phone)
- Problems done: **0 / 200**

## Next step
Branch **`redis-es-lab`** (from main, never merged): Lab page `/redis-es-lab` with **all 27** Redis & ES problems, broken vs fixed side by side,
Elasticsearch 8.18.8 as compose profile `search`. How to test: `docs/07` → *Lab*. Batches 1 and 2 pushed; **batch 3 (E06 E07 E08 E10 E13) built and
verified, committed and pushed (`347a67f`).** The Redis & ES track is then complete; nothing planned after it.

All setup phases are done. The user practises **P001–P200 manually, one by one** (help only when asked). Clean starting point: tag `base-v1` (pushed).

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
| 2026-12-20 | **Phase order changed: frontend (5) before load testing (4)** (user request) |
| 2026-12-20 | Browser calls `/api` on the frontend origin; **Nginx proxies to the backend** (no CORS in base; P097 adds a cross-origin setup on its branch) |
| 2026-12-20 | Base Nginx already has the SPA fallback (P195) and correct cache headers (P196): those problem branches remove them to reproduce the bug |
| 2026-12-20 | Base app code is written correctly (projections, allow-listed sort, page cap 100, ProblemDetail); bugs live only on problem branches |
| 2026-12-20 | Angular built/tested only in Docker (`node:20-alpine`, `node_modules` in volume `practiceprod_frontend-node-modules`); user's global Node/nvm untouched |
| 2026-12-20 | Phone layout: orders table = #(+customer), status, total; detail items hide unit price |
| 2026-12-20 | Practice guide/tracker shown in the UI straight from `docs/reference` (bind mount, read-only); no backend, no editing from the UI |
| 2026-12-22 | Redis & Elasticsearch problems are a **second track**: ids R01–R13 / E01–E14, own `redis-es-guide.md` + `redis-es-tracker.csv`; Elasticsearch 8 (not OpenSearch), no Kibana by default, 2 backend replicas only when R03/R04/R11 start (defaults, see docs/07) |
| 2026-12-20 | `.gitattributes` forces LF (CRLF breaks shell scripts and mvnw in containers) |

## Gotchas
- Postgres container has Docker's default 64 MB `/dev/shm`: two big parallel-hash queries at once fail with "could not resize shared memory segment". Run them one after the other (E06), or raise `shm_size`.
- Nginx proxies `/api` with a 30 s read timeout: keep every lab run well under it (E14/E12/R06 were shrunk for that).
- Lettuce `executePipelined` from many threads opens a dedicated connection per call (slow): use a Lua script for multi-command steps.
- `new Random(i).nextInt(2)` for consecutive seeds gives the same value: draw from one seeded `Random` instead.
- Angular 17 has no `@let` (Angular 18.1+): use `@if (x; as y)` instead.
- Spring Data Redis `connection.execute("MEMORY", ...)` fails with "Unknown redis exception": for HyperLogLogs use `STRLEN` (an HLL is a string).
- Never call `setFetchSize` on the shared `JdbcTemplate` bean (it changes every query): make a local `new JdbcTemplate(dataSource)`.
- Elasticsearch is optional: `management.health.elasticsearch.enabled=false`, and tests point `spring.elasticsearch.uris` at a closed port.
- Profiling mode: `jcmd` needs `-e JAVA_TOOL_OPTIONS=` on `docker compose exec`, or it inherits the JMX port and fails. The normal image is a JRE (no `jcmd`).
- The `k6` service has no `depends_on` on purpose, so a run never recreates a backend that is in profiling mode.
- Load-test numbers can double while the laptop is busy: 3 runs, use the middle one. Baseline for `smoke.js` with 20 users/30 s: p95 ≈ 2.3 s (Hikari pool 10/10, requests queue).
- Git Bash rewrites `/opt/...` paths in `docker exec` commands: prefix them with `MSYS_NO_PATHCONV=1`.
- `.env` can't be `source`d in bash (unquoted spaces in `JAVA_TOOL_OPTIONS`). Don't quote values either:
  Spring's `.env[.properties]` import would keep the quotes. Read values with `grep`, or use `docker compose config`.

- System `JAVA_HOME` = JDK 17, so `./mvnw` fails with "release version 21 not supported". Export JAVA_HOME to the Temurin 21 path first (see AGENT.md rule 3).
- Tests never call `main()`: anything that must run on every boot goes in `META-INF/spring.factories` (like `DefaultTimeZoneListener`).
- Windows' JVM zone id is `Asia/Calcutta`; we force `Asia/Kolkata` from `TZ`.

- `docker compose run --rm seed` **wipes** all base tables. Rerun it after any problem that changes data, to get back to the same baseline.

- pgAdmin 9 resolves `PassFile` **relative to the user's storage dir** (`/var/lib/pgadmin/storage/<email @→_>/`), not as an absolute path. Absolute path → "fe_sendauth: no password supplied".

- Files written from Windows (Python text mode, some editors) get **CRLF**; a CRLF shell script fails in Alpine with "not found".
  Write with `newline='\n'`; the frontend/backend Dockerfiles strip `\r` from their scripts as a safeguard.
- Busybox `wget localhost` resolves to `::1`; Nginx listens on IPv4 only, so healthchecks must use `127.0.0.1`.
- Headless Chrome `--window-size` can't go below ~500 px (screenshots get clipped). For phone checks use puppeteer viewport emulation (`scripts/e2e`).
- Angular 17: an `as` alias is only allowed on the primary `@if`, not on `@else if`.
- Nginx `proxy_pass` uses a variable + `resolver 127.0.0.11`, so a recreated backend (new IP) works without restarting the frontend.

## Environment facts
- Windows 11, VS Code, Git Bash + PowerShell. Docker 29 + Compose v5 running.
- Java 21.0.13 Temurin ✅ · Node 26 ✅ · Angular CLI installed ✅ · Maven ❌ (use wrapper)

## Open questions
- (none)

## Session log
- **2026-12-22**: System page (user request, on `redis-es-lab`): new `GET /api/system/services` (Postgres, Redis, Kafka, Elasticsearch: up, version, detail, ms;
  checks in parallel, 5 s cap each; Elasticsearch optional → amber "not running" + start command), service cards + "Degraded: X down" banner. Verified: 29 backend tests, e2e 101/101.
- **2026-12-22**: Lab batch 3 on `redis-es-lab`: E06 (lab-orders, 1M orders denormalised), E07 (lab_audit_event 300k + lab-audit), E08 (date_histogram),
  E10 (outbox → Kafka `lab.e10.product-changed` → @KafkaListener, off in tests), E13 (dynamic vs strict/flattened, shards). Orders setup ~70 s (button on the page).
  Flyway V1003. Verified: 28 backend tests, 25 unit, prod build, e2e 99/99, screenshots. Tracker: 27/27 Done (100%). Pushed.
- **2026-12-22**: Lab batch 2 on `redis-es-lab`: R03 R04 R06 R09 R11 R12 R13 (pods simulated in-JVM, Redis real), E05 E09 E11 E12 E14 (own small indices for E11/E12/E14);
  Flyway V1002; SearchSetup reusable (indexDefinition(alias), bulkLoad). Verified: 24 backend tests, prod build, e2e 95/95, screenshots. Tracker: 22 Done (81%).
- **2026-12-22**: Built branch `redis-es-lab` (user chose: lab branch + Lab page, first batch of 10). Backend `problems/r01..r10`, `e01..e04`, `lab` (status, load runner,
  catalogue generator, background setup with progress, ES low-level client); Flyway `V1001__lab_redis_es.sql`; compose `elasticsearch` (profile `search`);
  Angular `features/lab` (run cards, search cards, autocomplete). Verified: 18 backend tests (Redis Testcontainer added), prod build, e2e 89/89, screenshots.
  Fixed while testing: R10 500 (MEMORY USAGE), R01 hit-latency race, metric grid wrapping, `@let` not in Angular 17. Tracker: 10 rows Done with numbers.
- **2026-12-22**: Redis & ES track end to end (user request, not committed): `docs/reference/redis-es-guide.md` (27 problems) + tracker CSV, `docs/07` finalised with decisions,
  UI pages `/redis-es`, `/redis-es/:id`, `/redis-es-guide` (track config in `core/practice.ts`, per-track store cache, sidebar + breadcrumb).
  Verified: prod build, 25/25 unit tests, 81/81 e2e (12 new), screenshots desktop + phone. Seed product/audit text is too artificial for search: ES problems need their own seed.
- **2026-12-22**: Wrote the first draft of `docs/07-redis-elasticsearch-problems.md`.
- **2026-12-20**: Last additions before practising, pushed; tag `base-v1` moved here: sidebar hide/show on desktop (menu button or logo, remembered),
  `/load-tests` page (k6 runs + before/after, via Nginx `/prometheus/api/v1/query`). Fixed the Grafana "Failed requests" panel (one failure showed as 100%).
  Verified: 69/69 e2e, 23/23 unit tests, page with Prometheus down, screenshots desktop + phone.
- **2026-12-20**: Phase 4 built, reviewed and pushed: compose service `k6` (2.4.0) + `load-tests/`, remote write to Prometheus,
  Grafana dashboard `k6-load.json`, `docker-compose.profiling.yml` (JMX + JDK image), Tomcat thread metrics on.
  Verified: k6 totals = dashboard table, failing run exits 99, JMX client, JFR, thread dump, mode off closes the port, 11 backend tests, 59/59 e2e.
- **2026-12-20**: UI fix (user request, pushed): clipped icons on the System page tool cards (`.mat-icon` no longer shrinks, global),
  Material tooltips where text is truncated (`shared/ellipsis-tooltip.directive.ts`) or extra info helps,
  slim dark sidebar scrollbar, readable selected menu item. Verified: 59/59 e2e, 16/16 unit tests.
- **2026-12-20**: Practice pages (user request, pushed): `/practice` tracker, `/practice/P061` problem page,
  `/guide` full guide with TOC + `#P061` deep links. Files come from `docs/reference` (read-only bind mount, Nginx `/reference/`),
  parsed in the browser (`core/practice.ts`, `marked` 15). Also made the e2e sort check wait for data (it was flaky on the unindexed sort).
  Verified: 53/53 e2e, 16/16 unit tests, prod build without warnings, screenshots desktop + phone.
- **2026-12-20**: UI branding pass (before Phase 4, user request), pushed as `97b2552`. Logo + favicon (svg/ico/png/manifest),
  design system in `styles.scss`, dark sidebar with tool links (ports via env.js), sticky top bar (health pill, IST clock), new dashboard
  (KPIs, donut, latest orders), chip filters + avatars on orders, progress tracker on detail, new System + 404 pages.
  Fixed: CRLF in `40-env-js.sh` broke the container (all files converted to LF; Dockerfiles now strip CRs), Revenue KPI overflow (₹ Cr short form),
  truncated sidebar labels. Verified: 34/34 e2e, 9/9 unit tests, screenshots desktop + phone.
- **2026-12-20**: Phase 5 (frontend) built, reviewed and pushed. Read API + 7 tests; Angular 17 app; Nginx image; compose `frontend`.
  Bugs found and fixed while verifying: toolbar shrinking on long pages, phone table cutting off Total, frontend healthcheck (IPv6 localhost).
  Verified: cold restart all healthy, 24/24 e2e, backend recreate without frontend restart, 11 backend tests, 9 unit tests.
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
