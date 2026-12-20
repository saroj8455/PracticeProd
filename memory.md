# memory.md: Project state (update after every step)

> Short and current. Newest session log entry goes on top. If this file and the code disagree, the code wins:
> fix this file.

## Current state
- **Phase 0** (docs & config) ✅ · **Phase 1** (git + Docker infra) ✅ DONE 2026-12-20
- Core stack runs: postgres, redis, kafka (KRaft), kafka-ui, prometheus, grafana: all healthy, all from `.env`
- Timezone **IST (Asia/Kolkata)** verified in Postgres (`show timezone`), container `date`, Kafka JVM
- Prometheus job `backend` is DOWN on purpose (backend not built yet). Grafana has the datasource + "PracticeProd · JVM & Spring Boot" dashboard
- Git: `main` pushed to public GitHub repo **https://github.com/saroj8455/PracticeProd**
- **No application code yet.** Problems done: **0 / 200**

## Next step
**Phase 2: backend skeleton** (see `docs/04-build-plan.md`): Spring Boot 3.5 + Java 21 via Maven wrapper in `backend/`,
`application.yml` from env (+ `../.env` import), backend JVM gets `-Duser.timezone=${TZ}`, Actuator on 8081, Flyway base schema,
Dockerfile + `backend` service in compose → `curl localhost:8080/api/ping` works and the Prometheus `backend` target is UP.
Wait for the user to say "go" before starting.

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
| 2026-12-20 | `.gitattributes` forces LF (CRLF breaks shell scripts and mvnw in containers) |

## Gotchas
- Git Bash rewrites `/opt/...` paths in `docker exec` commands: prefix them with `MSYS_NO_PATHCONV=1`.
- `.env` can't be `source`d in bash (unquoted spaces in `JAVA_TOOL_OPTIONS`). Don't quote values either:
  Spring's `.env[.properties]` import would keep the quotes. Read values with `grep`, or use `docker compose config`.

## Environment facts
- Windows 11, VS Code, Git Bash + PowerShell. Docker 29 + Compose v5 running.
- Java 21.0.13 Temurin ✅ · Node 26 ✅ · Angular CLI installed ✅ · Maven ❌ (use wrapper)

## Open questions
- (none)

## Session log
- **2026-12-20**: Phase 1 done. Switched TZ to IST, wrote `docker-compose.yml`, Prometheus template, Grafana provisioning and dashboard,
  `.gitattributes`. Verified health, a Kafka produce/consume round-trip, Redis policy, the Grafana datasource and IST. git init, created the public GitHub repo, pushed.
- **2026-12-20**: Read the 200-problem guide and tracker. Created docs (`docs/00–06`), copied the guide and tracker to
  `docs/reference/`, created `.env`, `.env.example`, `.gitignore`, `AGENT.md`, `CLAUDE.md`, `memory.md`, `README.md`.
  No code written (user asked for docs first).
