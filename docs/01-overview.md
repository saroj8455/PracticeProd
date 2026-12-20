# 01 · Overview & Goals

## What this project is

PracticeProd is **one base project** for practising **200 real production and development problems**
that happen in Java 21 + Spring Boot 3 + Angular systems. The full problem list is in
[reference/practice-guide.md](reference/practice-guide.md). Progress is tracked in
[reference/practice-tracker.csv](reference/practice-tracker.csv).

For every problem the loop is:

1. **Build the broken version**: reproduce the bug on purpose.
2. **Measure it**: k6, VisualVM/JMC, `EXPLAIN ANALYZE`, Grafana, DevTools.
3. **Fix it.**
4. **Measure again**: record the before and after numbers in the tracker.
5. **Tell it**: a 60–90 s interview story (what users saw → how found → what changed → number → prevention).

## Goals

| Goal | How |
|---|---|
| Portfolio of 200 real fixes | One git branch pair per problem: `pNNN-<slug>-broken` → `pNNN-<slug>-fixed` |
| Believable numbers | Each problem has a before/after metric in the tracker |
| Same environment every time | Everything runs in Docker; all config comes from the root `.env` |
| Fast restart after a break or context loss | `memory.md` holds the current state; `AGENT.md` and `CLAUDE.md` hold the rules |

## Non-goals

- Not a real product. The domain (shop: customers, products, orders) exists only to give the problems realistic data.
- No cloud deployment. Kubernetes problems (P176–P190) use local **kind** or **minikube**.

## The 12 problem areas

| # | Area | IDs | Main infra needed |
|---|---|---|---|
| 1 | Java Code Optimization | P001–P020 | backend only |
| 2 | Memory & JVM | P021–P040 | backend + Postgres, VisualVM/MAT |
| 3 | Concurrency & Threading | P041–P060 | backend + Postgres |
| 4 | Database, JPA & SQL | P061–P085 | Postgres (+ Mongo for P085) |
| 5 | Spring Boot & REST | P086–P105 | backend (+ Nginx for P096) |
| 6 | Microservices & Patterns | P106–P125 | extra small services + WireMock/Toxiproxy |
| 7 | Kafka & Messaging | P126–P140 | Kafka (+ RabbitMQ for P140) |
| 8 | Caching & Redis | P141–P150 | Redis |
| 9 | High Load & Performance | P151–P165 | k6, Grafana, async-profiler |
| 10 | Security | P166–P175 | ZAP, Dependency-Check |
| 11 | Docker & Kubernetes | P176–P190 | Docker, kind/minikube |
| 12 | Angular / Frontend | P191–P200 | Angular app |

Optional services such as Mongo, RabbitMQ, WireMock, Toxiproxy, Zipkin, Loki and Nginx are added later as
**docker compose profiles**, only when a problem needs them. The core stack stays light.
