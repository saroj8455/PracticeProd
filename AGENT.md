# AGENT.md: Rules for any AI agent or new developer

> **Start here.** Read this file, then `memory.md` (current state and next step). Read `docs/` only when needed.
> Don't re-plan what's already decided. Continue from `memory.md` → "Next step".

## 1. What this project is
A Dockerized **Java 21 + Spring Boot 3.5 + Angular 17** base project for practising **200 real prod/dev problems**
(P001–P200). For each problem: build it broken → measure → fix → measure → record the numbers.
- Problem definitions: `docs/reference/practice-guide.md` (search `### P061`)
- Progress tracker: `docs/reference/practice-tracker.csv`
- Redis & Elasticsearch track (R01–R13, E01–E14): `docs/reference/redis-es-guide.md` + `redis-es-tracker.csv`, overview/plan in `docs/07`
- Plan and phases: `docs/04-build-plan.md`

## 2. Hard rules
1. **Config only from the root `.env`.** Never hard-code ports, hosts, users or passwords in compose, `application.yml`,
   Dockerfiles or Angular. Add any new variable to `.env` **and** `.env.example` **and** `docs/03-environment-variables.md`.
2. **Everything runs in Docker** (`docker compose up -d`). The IDE run path must also work (Spring imports `../.env`).
3. **Maven = `./mvnw`** (Maven isn't installed globally). The system `JAVA_HOME` points to **JDK 17**, so for local builds run
   `export JAVA_HOME="C:/Program Files/Eclipse Adoptium/jdk-21.0.13.9-hotspot"` first (Git Bash). Docker builds are unaffected.
4. **One package per problem**: `backend/src/main/java/com/practiceprod/problems/pNNN/`, endpoints `/api/problems/pNNN/**`.
   Angular: `frontend/src/app/problems/pNNN/`. Don't change shared `domain/` code to make a problem's bug happen.
5. **Branches:** `pNNN-<slug>-broken` from `main`, then `pNNN-<slug>-fixed` from it. Never merge problem branches into `main`.
6. **Do only the step that was asked for.** The user practises one problem at a time. Don't start the next problem or
   phase without being asked. Don't refactor unrelated code.
7. **Measure.** No fix is "done" without before/after numbers (see `docs/06-measurement-toolkit.md`).
8. **After finishing any step, update `memory.md`** (state, next step, session log line). Tick boxes in `docs/04-build-plan.md`.
9. Commit only when the user asks. Never commit `.env`.
10. **Frontend = Angular 17 only** (don't upgrade), **Angular Material** for components and the responsive layout,
    **Bootstrap utilities only** (no Bootstrap components, grid or JS). Build with Node 20 (local Node 26 is unsupported by Angular 17).
11. The user is on **Windows** (PowerShell / Git Bash). Docker Desktop is running. Paths in docs use forward slashes.

## 3. Conventions
- Java package root: `com.practiceprod`. Constructor injection, records for DTOs, no entities returned from controllers
  (except on a `-broken` branch where that *is* the bug).
- DB migrations: Flyway, `backend/src/main/resources/db/migration/V<n>__<desc>.sql`. Problem-specific tables:
  `V1xxx__pNNN_<desc>.sql` on the problem branch only.
- Errors: `ProblemDetail` through the global `@RestControllerAdvice`.
- Time zone: **IST (`Asia/Kolkata`) everywhere** (`TZ` in `.env`: containers, Postgres, JVMs, Grafana). Store `Instant` / `timestamptz`.
- Load tests: `load-tests/pNNN.js` (k6, reuse `load-tests/lib/common.js`). Seed: `scripts/seed/seed.sql` (base tables only). A problem that needs extra data
  adds its own `scripts/seed/pNNN.sql` on its branch; don't change the base seed shape (other problems' numbers depend on it).
- Problem write-up: `docs/problems/pNNN.md` (template in `docs/05-problem-workflow.md`).

## 3b. Frontend conventions
- Angular 17 standalone components + signals; pages lazy-loaded in `app.routes.ts`; API calls only through `core/api.service.ts`.
- Phone/desktop switch: `isHandsetSignal()` from `core/layout.ts` (don't duplicate BreakpointObserver code).
- Material components for UI, Bootstrap **utility classes** for spacing/flex/text. Component styles: warn 4 KB / error 8 KB (budget).
- **Branding / design system** lives in `frontend/src/styles.scss` (`--pp-*` tokens, `.pp-card`, `.pp-status-*`, `.pp-table`, `.pp-skeleton`; Inter + Material Icons Round).
  Markdown: `shared/markdown.component.ts` (`marked`, styled by `.pp-md`). Practice pages read `docs/reference` via `/reference/` (see docs/02).
  Reuse `shared/` `app-brand-logo`, `app-page-header`, `app-avatar`, `app-status-chip` for new pages. Logo/favicons: `frontend/src/assets/brand/`, `favicon.svg/.ico`, `manifest.webmanifest`.
- Sidebar open/closed state lives in `layout/shell.component.ts` (`menuOpen`, remembered in localStorage on desktop); the logo and menu button toggle it.
- Tooltips: Material only, never the native `title` attribute. Text that may be cut off: `[appEllipsisTooltip]` (opens only when truncated); extra info: `[matTooltip]`.
- Never install or run Angular with the local Node 26. Use Docker:
  `docker run --rm -v "<repo>/frontend:/app" -v practiceprod_frontend-node-modules:/app/node_modules -w /app node:20-alpine npx ng build`
  (Git Bash: prefix with `MSYS_NO_PATHCONV=1`). Unit tests: same, with `apk add chromium`, `CHROME_BIN=/usr/bin/chromium-browser`, `npm run test:ci`.
- Don't switch the user's global Node with nvm.

## 4. Ports (from `.env`)
| Service | Port | | Service | Port |
|---|---|---|---|---|
| Backend API | 8080 | | Prometheus | 9090 |
| Actuator | 8081 | | Grafana | 3000 |
| Postgres | 5432 | | Kafka (host) | 9092 |
| Redis | 6379 | | Kafka UI | 8090 |
| Angular | 4200 | | pgAdmin | 5050 |

## 5. Common commands
```bash
docker compose up -d                 # start the core stack
docker compose up -d --build backend # rebuild the backend after code changes
docker compose ps                    # health status
docker compose logs -f backend
docker compose down                  # stop (keeps volumes); add -v to wipe data
cd backend && ./mvnw test            # tests (Testcontainers; needs JAVA_HOME=JDK 21, see rule 3)
curl localhost:8080/api/ping         # smoke check
docker compose up -d --build frontend # rebuild the Angular app (Node 20 inside Docker)
(cd scripts/e2e && npm install && npm test)   # UI smoke test, 81 checks (101 on redis-es-lab): run before handing work back
docker compose run --rm -e TEST_ID=p061-before k6 run smoke.js   # load test → page /load-tests or Grafana (docs/06)
docker compose -f docker-compose.yml -f docker-compose.profiling.yml up -d --build backend   # profiling mode on (JMX 9010, jcmd); off: up -d backend
docker compose run --rm seed         # DESTRUCTIVE: truncate + reseed (~40 s, 1M orders); needs backend started once (Flyway)
docker compose run --rm -e SEED_ORDERS=100000 seed   # smaller run
docker compose --profile search up -d elasticsearch  # redis-es-lab branch: Elasticsearch for the lab page /redis-es-lab
```

## 6. Where to find things
| Need | File |
|---|---|
| Current state / next step | `memory.md` |
| Architecture and layout | `docs/02-architecture.md` |
| Env variables | `docs/03-environment-variables.md` |
| Build phases | `docs/04-build-plan.md` |
| How to do a problem | `docs/05-problem-workflow.md` |
| How to measure | `docs/06-measurement-toolkit.md` |
