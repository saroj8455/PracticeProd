# 03 · Environment Variables (root `.env`)

**Rule: the root `.env` is the only place where configuration values live.** No hard-coded ports,
hosts or passwords in `docker-compose.yml`, `application.yml`, Dockerfiles or Angular code. Those files
only **reference** variables.

## How each part reads `.env`

| Consumer | Mechanism |
|---|---|
| docker compose | Loads `./.env` automatically. Use `${VAR}` in `docker-compose.yml`; pass to containers with `env_file: .env` or `environment:` |
| Spring Boot (in Docker) | Gets the variables as container env vars. `application.yml` uses `${POSTGRES_HOST}` etc. |
| Spring Boot (from IDE) | `application.yml` contains `spring.config.import: optional:file:../.env[.properties]`, so the same file is read without Docker |
| Angular | `API_BASE_URL` is written into `assets/env.js` when the Nginx container starts (one image for all envs) |
| k6 / seed scripts | Run through `docker compose run`, so they get the same env |

## Variable reference

| Variable | Used by | Purpose |
|---|---|---|
| `COMPOSE_PROJECT_NAME` | compose | Prefix for container, network and volume names |
| `TZ` | all containers, Postgres, Kafka JVM, Grafana | **Asia/Kolkata (IST)** everywhere. The backend JVM also gets `-Duser.timezone=${TZ}` (Phase 2). Store instants as `Instant`/`timestamptz` |
| `REDIS_MAXMEMORY_POLICY` | redis | Eviction policy (default `allkeys-lru`; P146 changes it) |
| `ELASTICSEARCH_IMAGE`, `ELASTICSEARCH_HOST`, `ELASTICSEARCH_PORT` | elasticsearch, backend | Search engine for the Redis & ES lab (compose profile `search`, `redis-es-lab` branch). Host is `elasticsearch` inside Docker |
| `ELASTICSEARCH_HEAP`, `ELASTICSEARCH_MEMORY_LIMIT` | elasticsearch | JVM heap (`-Xms`/`-Xmx`) and container memory limit |
| `KAFKA_UI_IMAGE` | kafka-ui | Kafka UI image (kafbat) |
| `APP_NAME`, `APP_PORT`, `MANAGEMENT_PORT` | backend | App name (logs/metrics tag), API port, Actuator port |
| `SPRING_PROFILES_ACTIVE` | backend | `local` by default |
| `JAVA_TOOL_OPTIONS`, `APP_MEMORY_LIMIT` | backend | JVM flags, container memory limit (small on purpose for memory problems) |
| `JMX_PORT` | backend (profiling mode only) | JMX port, published on 127.0.0.1 (`docker-compose.profiling.yml`) |
| `K6_IMAGE` | k6 | Load-test image. Per run: `TEST_ID`, `K6_VUS`, `K6_DURATION` via `-e` |
| `LOG_LEVEL_APP` | backend | Log level for `com.practiceprod` |
| `POSTGRES_*`, `DB_POOL_MAX_SIZE` | postgres, backend | DB image, host, port, name, credentials, Hikari pool size |
| `REDIS_*` | redis, backend | Image, host, port, password, maxmemory |
| `KAFKA_*` | kafka, kafka-ui, backend | Image, host bootstrap, external port, KRaft cluster id, UI port |
| `PGADMIN_IMAGE`, `PGADMIN_PORT`, `PGADMIN_EMAIL`, `PGADMIN_PASSWORD` | pgadmin | Image, port, web login (the email must look like a real address) |
| `PROMETHEUS_*`, `GRAFANA_*` | observability | Images, ports, Grafana admin login |
| `FRONTEND_PORT` | frontend | Host port of the Nginx container serving the Angular app |
| `API_BASE_URL` | frontend | Path the **browser** calls: `/api` (same origin; Nginx proxies it to `backend:${APP_PORT}`). Written to `assets/env.js` at container start |
| `SEED_CUSTOMERS`, `SEED_PRODUCTS`, `SEED_ORDERS`, `SEED_AUDIT_LOGS` | seed | Row counts (override per run: `docker compose run --rm -e SEED_ORDERS=100000 seed`) |
| `SEED_RANDOM` | seed | `setseed()` value (-1..1): the same data on every run, so measurements compare like with like |

## Adding a new variable

1. Add it to **`.env`** and to **`.env.example`** (placeholder value for secrets).
2. Reference it as `${VAR}` in compose or `application.yml`.
3. Add a row to the table above.

## Secrets

- `.env` is git-ignored; `.env.example` is committed with `change_me` placeholders.
- Local passwords only. Problem P090/P181 (secrets in Git or in images) is practised on purpose, on its own branch.
