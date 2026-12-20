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

## Phase 4 · Load testing & profiling tools
- [ ] `load-tests/smoke.js` k6 script; run with `docker run --rm -i --network practiceprod_default grafana/k6 run - < load-tests/smoke.js`
- [ ] (optional) k6 → Prometheus remote write so k6 results appear in Grafana
- [ ] Note how to attach VisualVM/JMC to the container (JMX port, profile `jmx`)
- **Done when:** a k6 smoke test runs and its latency shows in Grafana.

## Phase 5 · Frontend skeleton
- [ ] **Angular 17** app in `frontend/` (standalone, signals, routing, HttpClient, interceptor), scaffolded with `npx @angular/cli@17` on Node 20
- [ ] **Angular Material 17** for components and the responsive layout (toolbar + sidenav, `BreakpointObserver`)
- [ ] **Bootstrap 5 utilities only** (`bootstrap/dist/css/bootstrap-utilities.min.css`), no full Bootstrap CSS/JS
- [ ] `API_BASE_URL` comes from runtime `env.js` (from `.env`)
- [ ] `frontend/Dockerfile` (`node:20-alpine` build → nginx), with deep-link fallback NOT yet configured (that's P195)
- [ ] One page that lists orders from the backend
- **Done when:** `localhost:4200` shows orders from the API.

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
