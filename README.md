# PracticeProd

Practising **200 real production and development problems** on one Dockerized Java 21 + Spring Boot 3 + Angular project:
build each problem broken, measure it, fix it, measure again.

- Problems: [docs/reference/practice-guide.md](docs/reference/practice-guide.md)
- Progress: [docs/reference/practice-tracker.csv](docs/reference/practice-tracker.csv)
- Docs: [docs/00-index.md](docs/00-index.md)
- Current status: [memory.md](memory.md)

## Quick start
The full stack (Angular app, Spring Boot API, Postgres, Redis, Kafka, monitoring, pgAdmin) runs in Docker. All containers run in **IST**.
```bash
cp .env.example .env      # then set passwords
docker compose up -d                   # whole stack
docker compose run --rm seed          # load 1M orders (~40 s)
docker compose run --rm k6 run smoke.js  # load test, results in Grafana
```
| URL | What |
|---|---|
| **http://localhost:4200** | **Angular app** (dashboard, orders) |
| http://localhost:8080/api | Backend API |
| http://localhost:8081/actuator/health | Health |
| http://localhost:3000 | Grafana |
| http://localhost:9090 | Prometheus |
| http://localhost:8090 | Kafka UI |
| http://localhost:5050 | pgAdmin (login = `PGADMIN_EMAIL` / `PGADMIN_PASSWORD` from `.env`; server "PracticeProd" is pre-registered) |
