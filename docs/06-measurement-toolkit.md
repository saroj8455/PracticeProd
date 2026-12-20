# 06 · Measurement Toolkit

Measure first, change one thing, measure again.

> Git Bash tip: prefix `docker exec`/`docker compose exec` commands that contain `/opt/...` or `/dumps` paths with
> `MSYS_NO_PATHCONV=1`, otherwise Git Bash rewrites them to Windows paths.

| What | Tool | How (in this project) |
|---|---|---|
| HTTP load, latency p50/p95/p99 | **k6** | `docker run --rm -i --network practiceprod_default grafana/k6 run - < load-tests/pNNN.js` (target `http://backend:8080`) |
| App metrics dashboards | **Prometheus + Grafana** | Grafana `localhost:3000`, Prometheus `localhost:9090` |
| Raw metrics | **Actuator** | `localhost:8081/actuator/prometheus`, `/actuator/metrics/<name>` |
| Heap, threads, CPU live | **VisualVM / JDK Mission Control** | Connect over JMX (JMX port is exposed only with a `jmx` profile, added in Phase 4) |
| CPU / allocation flame graphs | **async-profiler / JFR** | `docker exec <backend> jcmd 1 JFR.start duration=60s filename=/dumps/rec.jfr` |
| Heap dumps | **Eclipse MAT** | `/dumps` volume (`-XX:HeapDumpPath=/dumps`) |
| Thread dumps | `jstack` / Actuator | `docker exec <backend> jcmd 1 Thread.print` |
| SQL plans | **EXPLAIN ANALYZE** | `docker exec -it practiceprod-postgres-1 psql -U $POSTGRES_USER $POSTGRES_DB` |
| Query count per request | Hibernate statistics / datasource-proxy | turn on per problem |
| Kafka lag | **Kafka UI** | `localhost:8090` |
| Redis | `redis-cli` / RedisInsight | `docker exec -it practiceprod-redis-1 redis-cli -a $REDIS_PASSWORD` |
| Angular | Chrome DevTools, Angular DevTools, Lighthouse | `localhost:4200` |
| Micro-benchmarks | JMH | only for P001–P020 when a stopwatch isn't enough |

## Key Grafana / Prometheus metrics
- `http_server_requests_seconds` (latency by URI)
- `jvm_memory_used_bytes`, `jvm_gc_pause_seconds`, `jvm_threads_live_threads`
- `hikaricp_connections_active` / `_pending` / `_usage_seconds`
- `tomcat_threads_busy_threads`
- `kafka_consumer_fetch_manager_records_lag`
- `cache_gets_total{result="hit|miss"}`
