# 04 · Build Plan (base project, before any problem)

Build the base **once**, in phases. Each phase ends with a check you can see working. Update
`memory.md` after every phase.

## Phase 0 · Docs & config ✅
- [x] `docs/`, `AGENT.md`, `CLAUDE.md`, `memory.md`, `README.md`
- [x] Root `.env`, `.env.example`, `.gitignore`
- [x] Copied the guide and tracker into `docs/reference/`

## Phase 1 · Repo + infrastructure (Docker only, no app code) ✅
- [x] `git init`, first commit on `main` → pushed to https://github.com/saroj8455/PracticeProd (public)
- [x] `docker-compose.yml` with: postgres, redis, kafka (KRaft), kafka-ui, prometheus, grafana
  - healthchecks on postgres, redis, kafka; named volumes; every value from `.env`
- [x] `infra/prometheus/prometheus.yml.tmpl` (rendered from `.env` at start; scrapes `backend:8081/actuator/prometheus`)
- [x] `infra/grafana/provisioning/` (Prometheus datasource + JVM/Spring dashboard)
- **Done when:** `docker compose up -d` → all containers show `healthy`; Grafana loads at :3000; Kafka UI at :8090.

## Phase 2 · Backend skeleton ✅
- [x] Spring Boot 3.5.16, Java 21, Maven wrapper (Maven 3.9.16), package `com.practiceprod`
- [x] Dependencies: web, data-jpa, validation, actuator, data-redis, kafka, cache, flyway, postgresql,
      micrometer-registry-prometheus, lombok, testcontainers (tests)
- [x] `application.yml` reads only env vars (+ `spring.config.import` of `../.env` for IDE runs); JVM TZ from `TZ` via `DefaultTimeZoneListener`
- [x] Actuator on `MANAGEMENT_PORT`, exposing only `health,info,prometheus,metrics`
- [x] Flyway `V1__base_schema.sql` with the base domain (see 02-architecture.md)
- [x] JPA entities + repositories for the base domain; global `@RestControllerAdvice` with ProblemDetail
- [x] `GET /api/ping` + health readiness/liveness groups
- [x] Multi-stage `backend/Dockerfile` (layered jar, JRE image, non-root user); added to compose
- **Done when:** `docker compose up -d --build` → `curl localhost:8080/api/ping` works and Prometheus target `backend` is UP.

## Phase 3 · Seed data ✅
- [x] `scripts/seed/seed.sql` (set-based `generate_series`, sizes from `SEED_*`, repeatable via `SEED_RANDOM`) + `run-seed.sh`
- [x] `docker compose run --rm seed` (compose service, profile `tools`) to load data
- Result (defaults): 1M orders, 2.5M items, 950k payments, 100k customers/users, 50k products, 500k audit rows, ~700 MB, **38 s**
- **Done when:** `select count(*) from orders` ≈ `SEED_ORDERS`; the seed run takes under ~2 min.

## Phase 4 · Load testing & profiling tools ✅
- [x] k6 as compose service `k6` (profile `tools`), `load-tests/smoke.js` + shared `lib/common.js`
- [x] k6 → Prometheus remote write → Grafana dashboard "Load test (k6 + backend)" with a before/after table per `TEST_ID`
- [x] Profiling mode `docker-compose.profiling.yml`: JMX on 127.0.0.1:9010 + JDK image (`jcmd`, JFR); how-to in `docs/06`
- [x] `tomcat_threads_*` metrics switched on (the "busy threads" panels were empty)
- **Done:** smoke test runs, its latency shows in Grafana, JMX client + JFR + thread dump verified
- [x] Later addition: `/load-tests` page in the app, sidebar can be hidden on desktop (e2e now 69 checks)

## Phase 5 · Frontend ✅ (done before Phase 4, user's choice)
- [x] Read API for the UI: `GET /api/orders` (paged, `status` filter, allow-listed `sort`, size capped at 100),
      `GET /api/orders/{id}`, `GET /api/dashboard/stats`; 7 MockMvc + Testcontainers contract tests
- [x] **Angular 17.3** app in `frontend/` (standalone, signals, `@if/@for`, lazy routes), built with Node 20 in Docker
- [x] **Angular Material 17** responsive shell (toolbar + sidenav: side on desktop, overlay on phones) + pages:
      Dashboard, Orders (server-side paging/sorting/filtering, state in the URL), Order detail, System, 404
- [x] **Bootstrap 5 utilities only** (`bootstrap-utilities.min.css`)
- [x] `en-IN` locale (₹ with lakh grouping), dates shown in `TZ` (IST) via runtime `env.js`
- [x] `frontend/Dockerfile` (`node:20-alpine` build → `nginx:1.27-alpine`); Nginx proxies `/api` → backend (same origin, no CORS),
      SPA deep-link fallback, `no-cache` index/env.js + immutable hashed assets, gzip, dynamic DNS for the backend
- [x] Tests: 9 Karma unit tests (headless Chromium in Docker) + `scripts/e2e` UI smoke test (24 checks, desktop + phone)
- **Done:** `localhost:4200` shows live data from 1M orders; full cold restart → all healthy; 24/24 e2e
- [x] Branding pass: logo, favicons, manifest, design system, premium pages (e2e now 34 checks)
- [x] Practice pages: `/practice` tracker, `/practice/:id`, `/guide` from `docs/reference` (e2e now 53 checks)
- [x] Redis & Elasticsearch track: `docs/07` + `reference/redis-es-guide.md` / `redis-es-tracker.csv`, pages `/redis-es`, `/redis-es/:id`, `/redis-es-guide` (e2e now 81 checks, 25 unit tests)
- [x] Branch `redis-es-lab`: Elasticsearch 8.18 (profile `search`), 1,00,000-product catalogue, R01 R02 R05 R07 R08 R10 E01–E04 broken vs fixed on `/redis-es-lab` (18 backend tests, e2e 89 checks)
- [x] Lab batch 2: R03 R04 R06 R09 R11 R12 R13 E05 E09 E11 E12 E14 (24 backend tests, e2e 95 checks)
- [x] Lab batch 3: E06 E07 E08 (orders + audit indices), E10 (outbox → Kafka), E13 (mappings/shards): all 27 done (28 backend tests, e2e 99 checks)
## Phase 6 · Practice loop starts
- [ ] Tag `main` as `base-v1`
- [ ] Start with **P001** and follow [05-problem-workflow.md](05-problem-workflow.md)

## Added later, only when a problem needs them (compose profiles)
| Service | Profile | First needed by |
|---|---|---|
| Nginx in front of the API | `edge` | P096 |
| WireMock | `stubs` | P053, P106 |
| Toxiproxy | `chaos` | P106 |
| Zipkin / Tempo | `tracing` | P102 |
| Extra services (payment, inventory) | `micro` | P106–P125 |
| MongoDB | `mongo` | P085 |
| RabbitMQ | `rabbit` | P140 |
| Loki + Promtail | `logs` | P186 |
| kind / minikube | (outside compose) | P182–P190 |
