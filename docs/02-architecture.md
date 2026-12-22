# 02 · Architecture & Repository Layout

## Tech stack (decided)

| Layer | Choice | Notes |
|---|---|---|
| Language | Java 21 (Temurin), **JVM time zone = `TZ` (Asia/Kolkata)** | Virtual threads are available for P059, P152, P153 |
| Framework | Spring Boot **3.5.16** | Web, Data JPA, Actuator, Validation, Data Redis, Kafka, Cache |
| Build | Maven via **Maven Wrapper** (`mvnw`) | Maven isn't installed globally, so always use `./mvnw` |
| DB | PostgreSQL 17 | Flyway for migrations |
| Cache | Redis 7.4 | Spring Cache + RedisTemplate |
| Messaging | Apache Kafka 3.9 (KRaft) | + Kafka UI |
| DB UI | pgAdmin 4 (9.20) | :5050; server pre-registered from `.env` (`infra/pgadmin/entrypoint.sh`) |
| Metrics | Micrometer → Prometheus → Grafana | Actuator on its own port (8081) |
| Frontend | **Angular 17** (standalone, signals, `@if/@for`, `@defer`) + **Angular Material 17** + **Bootstrap 5 utilities only** | Built with Node 20, served by Nginx in Docker |
| Load tests | k6 (run through Docker: `grafana/k6`) | Scripts in `load-tests/` |
| Containers | Docker Compose v2 | One root `docker-compose.yml` |

**Frontend rule (user decision, strict):** **Angular 17** exactly (not newer), **Angular Material** (+ CDK) for all
components and the responsive layout (toolbar, sidenav, `BreakpointObserver`), and **Bootstrap for utility classes
only** (`bootstrap-utilities.min.css`: spacing, flex, display, text). No full Bootstrap CSS or JS, no Bootstrap
components or grid. Angular 17 needs **Node 18.13+/20.x**, and the local Node is 26 (unsupported), so build in Docker with
`node:20-alpine` and scaffold with `npx @angular/cli@17` under Node 20.

## Target repository layout

```
PracticeProd/
├── .env                    # single source of config (git-ignored)
├── .env.example            # committed template
├── docker-compose.yml      # core stack + optional profiles
├── AGENT.md                # rules for any AI agent / new developer
├── CLAUDE.md               # Claude Code entry point (imports AGENT.md)
├── memory.md               # current state, decisions, next step, session log
├── README.md
├── backend/                # Spring Boot app (Maven wrapper)
│   ├── Dockerfile          # multi-stage, layered jar, non-root
│   └── src/main/java/com/practiceprod/
│       ├── PracticeProdApplication.java
│       ├── common/         # config, error handling, shared utils
│       ├── api/            # read API used by the Angular app (orders, dashboard)
│       ├── domain/         # base shop domain: customer, product, category, order, payment…
│       └── problems/       # ONE package per problem: p001/, p061/ …
│           └── p061/       # controller + service, endpoints under /api/problems/p061/**
├── frontend/               # Angular 17 + Material app
│   ├── Dockerfile          # node:20 build → nginx (runtime env.js, /api proxy)
│   ├── docker/             # nginx template + env.js writer (run at container start)
│   └── src/app/
│       ├── core/           # env.ts, api.service.ts, api.models.ts, error.interceptor.ts, layout.ts
│       ├── layout/         # shell (toolbar + responsive sidenav)
│       ├── shared/         # status-chip
│       ├── features/       # dashboard, orders (list + detail), practice (tracker, problem, guide), system, not-found
│       └── problems/       # pNNN/ for frontend problems (P191–P200), on problem branches only
├── infra/
│   ├── prometheus/prometheus.yml
│   └── grafana/provisioning/{datasources,dashboards}/
├── scripts/
│   ├── seed/               # SQL seeding of 100k–1M rows (docker compose run --rm seed)
│   └── e2e/                # UI smoke test (puppeteer-core + local Chrome)
├── load-tests/             # k6 scripts, one per problem: p061.js …
└── docs/                   # this folder
```

### Why one package per problem

Problems stay **isolated**: each one has its own endpoints at `/api/problems/pNNN/...`, so the broken
code of one problem never breaks another. On a `-broken` branch you see only that problem's bug, and the
`-fixed` branch diff shows only the fix. Shared domain entities live in `domain/` and are built once in Phase 2.

## Base domain (shared by most problems)

`customer`, `category` (tree, for P016), `product` (with a big `description` column for P071 and a `stock` column for P041),
`orders`, `order_item`, `payment`, `audit_log`, `users` (with email and role for P081/P095/P175), `outbox_event`.
Seeded with 100k–1M rows (see `.env` `SEED_*`).

## Runtime topology (core stack)

```
 Browser ──► frontend (nginx :4200) ── /api/* proxied ──► backend (:8080 /api)
                                         │  actuator :8081 ◄── prometheus (:9090) ◄── grafana (:3000)
                                         ├──► postgres (:5432) ◄── pgadmin (:5050)
                                         ├──► redis (:6379)
                                         └──► kafka (:19092 in docker / :9092 from host) ◄── kafka-ui (:8090)
```

## Base API (used by the Angular app)

| Endpoint | Notes |
|---|---|
| `GET /api/ping` | status, app, timezone, server time (IST) |
| `GET /api/dashboard/stats` | counts + revenue + orders by status (one SQL GROUP BY) |
| `GET /api/orders?status=&page=&size=&sort=&direction=` | `sort` ∈ id, createdAt, total, status (allow-list → 400 otherwise); size capped at 100 |
| `GET /api/orders/{id}` | customer, items, payments; 404 ProblemDetail if missing |

The base app is written **correctly** (DTO projections, no N+1, allow-listed sort, page cap). Problem branches add the
bugs in `problems/pNNN`. Known slow spot: order detail ~0.5 s, because the naive schema has no index on
`order_item.order_id` / `payment.order_id`. That's left on purpose for **P066**.

## Practice pages (no backend)

| Page | Shows |
|---|---|
| `/practice` | progress summary, per-category bars, filterable list of P001–P200 (filters in the URL) |
| `/practice/P061` | that problem from the guide + its tracker row, prev/next, suggested branch names |
| `/guide` (`#P061` deep link) | the whole guide with a table of contents |
| `/redis-es`, `/redis-es/R01`, `/redis-es-guide` | the same three pages for the Redis & Elasticsearch track (`redis-es-tracker.csv`, `redis-es-guide.md`); the route's `data.track` / the id prefix picks the files (`TRACKS` in `core/practice.ts`) |
| `/redis-es-lab` (branch `redis-es-lab` only) | runs the broken and fixed version of R01, R02, R05, R07, R08, R10, E01–E04 side by side (`features/lab/`, backend `problems/r0N`, `problems/e0N`, `problems/lab`) |
| `/load-tests` (`?before=&after=`) | k6 runs from Prometheus and a before/after comparison. Nginx proxies only `GET /prometheus/api/v1/query`; parsing in `core/load-tests.ts` |

`docs/reference/` is bind-mounted **read-only** into the frontend container at `/reference/` (Nginx: `no-cache`, real 404s,
gzip). Edit `practice-tracker.csv` → reload the page; no rebuild. Parsing is client-side (`core/practice.ts`, Markdown via `marked`).
Only works through the Docker frontend (the CLI dev server doesn't serve `/reference`).

## Hostnames: in Docker vs from the IDE

| Service | From host / IDE | From another container |
|---|---|---|
| Postgres | `localhost:5432` | `postgres:5432` |
| Redis | `localhost:6379` | `redis:6379` |
| Kafka | `localhost:9092` | `kafka:19092` |

`.env` holds the **host** values. `docker-compose.yml` overrides only the hostnames for the backend
container (for example `POSTGRES_HOST=postgres`). Ports, users and passwords always come from `.env`.
