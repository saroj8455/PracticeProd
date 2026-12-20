# 06 · Measurement Toolkit

Measure first, change one thing, measure again.

> Git Bash tip: prefix `docker exec`/`docker compose exec` commands that contain `/opt/...` or `/dumps` paths with
> `MSYS_NO_PATHCONV=1`, otherwise Git Bash rewrites them to Windows paths.

| What | Tool | How (in this project) |
|---|---|---|
| HTTP load, latency p50/p95/p99 | **k6** | `docker compose run --rm -e TEST_ID=pNNN-before k6 run pNNN.js` (details below) |
| Dashboards | **Grafana** | `localhost:3000` → folder PracticeProd: "Load test (k6 + backend)" and "JVM & Spring Boot" (raw data: Prometheus `localhost:9090`) |
| Raw metrics | **Actuator** | `localhost:8081/actuator/prometheus`, `/actuator/metrics/<name>` |
| Heap, threads, CPU live | **VisualVM / JDK Mission Control / jconsole** | Profiling mode, then connect to `localhost:9010` (below) |
| CPU / allocation recording | **JFR** | Profiling mode, `jcmd 1 JFR.start` (below); open the `.jfr` in JDK Mission Control |
| Heap dumps | **Eclipse MAT** | `/dumps` volume (`-XX:HeapDumpPath=/dumps`) |
| Thread dumps | `jcmd` | Profiling mode, `jcmd 1 Thread.print` (below) |
| SQL plans | **EXPLAIN ANALYZE** | `docker exec -it practiceprod-postgres-1 psql -U $POSTGRES_USER $POSTGRES_DB` |
| Query count per request | Hibernate statistics / datasource-proxy | turn on per problem |
| Kafka lag | **Kafka UI** | `localhost:8090` |
| Redis | `redis-cli` / RedisInsight | `docker exec -it practiceprod-redis-1 redis-cli -a $REDIS_PASSWORD` |
| Angular | Chrome DevTools, Angular DevTools, Lighthouse | `localhost:4200` |
| Micro-benchmarks | JMH | only for P001–P020 when a stopwatch isn't enough |

## Load tests with k6

```bash
docker compose run --rm k6 run smoke.js                                # 5 users, 30 s
docker compose run --rm -e TEST_ID=p061-before k6 run p061.js          # label the run
docker compose run --rm -e TEST_ID=p061-after  k6 run p061.js
docker compose run --rm -e K6_VUS=20 -e K6_DURATION=1m k6 run smoke.js # more load, no script change
```

- Scripts live in `load-tests/`. A new one only needs `options('pNNN')` and `get(path)` from `lib/common.js`; copy `smoke.js`.
- See and compare runs at `localhost:4200/load-tests`: name them `pNNN-before` / `pNNN-after` and the page pairs them by itself.
- In Grafana, "Final result per run and request" puts the `TEST_ID`s side by side: that's the before/after table.
- The run fails (exit code 99) if 1% or more of the requests fail.
- **Make numbers comparable:** same users, duration and data; laptop plugged in and nothing heavy running; **3 runs, use the middle one**.
  The same 20-user test normally gave p95 2.2-2.4 s, but 4.5-7.8 s during one slow spell on the laptop.

## Profiling mode (JMX + full JDK)

The normal image is JRE-only (no `jcmd`). Profiling mode swaps in a JDK image and opens JMX on `127.0.0.1:${JMX_PORT}`:

```bash
docker compose -f docker-compose.yml -f docker-compose.profiling.yml up -d --build backend   # on
docker compose up -d backend                                                                 # off
```

Both commands restart the backend. `k6` runs don't switch the mode back.

- **jconsole** (already in the local JDK 21): `& "C:/Program Files/Eclipse Adoptium/jdk-21.0.13.9-hotspot/bin/jconsole.exe" localhost:9010`
- **VisualVM:** File → Add JMX Connection → `localhost:9010`, no login, tick "Do not require SSL".
- **JDK Mission Control:** File → Connect → new connection, host `localhost`, port `9010`.

```bash
# Git Bash: run `export MSYS_NO_PATHCONV=1` first (because of the /dumps paths)
# -e JAVA_TOOL_OPTIONS= is required: otherwise jcmd inherits the JMX port and fails with "Address already in use"
docker compose exec -e JAVA_TOOL_OPTIONS= backend jcmd 1 Thread.print
docker compose exec -e JAVA_TOOL_OPTIONS= backend jcmd 1 GC.heap_dump /dumps/heap.hprof
docker compose exec -e JAVA_TOOL_OPTIONS= backend jcmd 1 JFR.start duration=60s filename=/dumps/rec.jfr
docker compose cp backend:/dumps/rec.jfr .
```

## Key Grafana / Prometheus metrics
- `http_server_requests_seconds` (latency by URI)
- `jvm_memory_used_bytes`, `jvm_gc_pause_seconds`, `jvm_threads_live_threads`
- `hikaricp_connections_active` / `_pending` / `_usage_seconds`
- `tomcat_threads_busy_threads`
- `kafka_consumer_fetch_manager_records_lag`
- `cache_gets_total{result="hit|miss"}`
