# 02 · Architecture & Repository Layout

## Tech stack (decided)

| Layer | Choice | Notes |
|---|---|---|
| Language | Java 21 (Temurin) | Virtual threads are available for P059, P152, P153 |
| Framework | Spring Boot 3.5.x | Web, Data JPA, Actuator, Validation, Data Redis, Kafka, Cache |
| Build | Maven via **Maven Wrapper** (`mvnw`) | Maven isn't installed globally, so always use `./mvnw` |
| DB | PostgreSQL 17 | Flyway for migrations |
| Cache | Redis 7.4 | Spring Cache + RedisTemplate |
| Messaging | Apache Kafka 3.9 (KRaft) | + Kafka UI |
| Metrics | Micrometer → Prometheus → Grafana | Actuator on its own port (8081) |
| Frontend | Angular (latest, standalone components, signals) | Served by Nginx in Docker |
| Load tests | k6 (run through Docker: `grafana/k6`) | Scripts in `load-tests/` |
| Containers | Docker Compose v2 | One root `docker-compose.yml` |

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
│       ├── domain/         # base shop domain: customer, product, category, order, payment…
│       └── problems/       # ONE package per problem: p001/, p061/ …
│           └── p061/       # controller + service, endpoints under /api/problems/p061/**
├── frontend/               # Angular app (+ Dockerfile, nginx.conf)
├── infra/
│   ├── prometheus/prometheus.yml
│   └── grafana/provisioning/{datasources,dashboards}/
├── scripts/
│   └── seed/               # SQL / Java seeding of 100k–1M rows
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
 Browser ──► frontend (nginx :4200) ──► backend (:8080 /api)
                                         │  actuator :8081 ◄── prometheus (:9090) ◄── grafana (:3000)
                                         ├──► postgres (:5432)
                                         ├──► redis (:6379)
                                         └──► kafka (:19092 in docker / :9092 from host) ◄── kafka-ui (:8090)
```

## Hostnames: in Docker vs from the IDE

| Service | From host / IDE | From another container |
|---|---|---|
| Postgres | `localhost:5432` | `postgres:5432` |
| Redis | `localhost:6379` | `redis:6379` |
| Kafka | `localhost:9092` | `kafka:19092` |

`.env` holds the **host** values. `docker-compose.yml` overrides only the hostnames for the backend
container (for example `POSTGRES_HOST=postgres`). Ports, users and passwords always come from `.env`.
