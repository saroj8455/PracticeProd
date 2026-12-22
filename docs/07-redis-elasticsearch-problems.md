# 07 · Problems solved with Redis and Elasticsearch

Production problems where the usual fix is **Redis** or **Elasticsearch**: what users see, why the database or the JVM alone
doesn't cope, which feature solves it, and how to reproduce it in this project.

- **Full write-up per problem** (symptom, root cause, fix with code, verify, practice): `docs/reference/redis-es-guide.md`
- **Progress:** `docs/reference/redis-es-tracker.csv` (same columns as the 200-problem tracker)
- **In the UI:** sidebar → *Redis & ES tracker* (`/redis-es`, problem pages `/redis-es/R01`) and *Redis & ES guide* (`/redis-es-guide#E10`)
- **Built (27 of 27):** all of R01–R13 and E01–E14 on branch `redis-es-lab`, testable on the **Redis & ES lab** page. See *Lab* below.

- **Already in the 200-problem guide** (don't duplicate): Redis caching failures P141–P150, distributed lock P121,
  big sessions P034, slow `LIKE '%term%'` P068, hot row P160. This doc links to them where they overlap.
- **Rule of thumb:** measure first. Many of these problems also have a Postgres-only fix (last section). Bring in Redis or
  Elasticsearch when that fix stops scaling, and show it with numbers.

## Where the project stands

| | Redis | Elasticsearch |
|---|---|---|
| Running | ✅ Redis 7.4 (`allkeys-lru`, 256 MB, password) | ❌ not in the stack |
| Spring | `spring-boot-starter-data-redis` already on the classpath, cache off (`spring.cache.type=none`) | Would need `spring-boot-starter-data-elasticsearch` |
| Data for demos | Good enough: 1M orders, 2.5M order items, 100k customers | **Not good enough:** product descriptions are random hex, only 10 product types ("Phone Model 1"), 10 cities, audit details are placeholders |
| Memory | ~8 MB used | Needs ~1 GB (+1 GB for Kibana). The running stack uses ~2 GB of the ~8 GB Docker has |

Measured in this project so far: `/api/dashboard/stats` p95 ≈ 1 s with 5 users, and the Hikari pool fills up (10/10) under
the 20-user smoke test (p95 ≈ 2.3 s). That is the natural "before" number for R01.

---

## Part A · Redis

| # | Problem (what users see) | Why the DB or JVM alone fails | Redis feature | Reproduce here | Measure |
|---|---|---|---|---|---|
| R01 | Dashboard and product pages are slow; the DB is busy with the same reads again and again | Every request re-runs the same `GROUP BY` / join; the pool fills up | Cache-aside with TTL (`@Cacheable` + `RedisCacheManager`), JSON values | `/api/dashboard/stats` (1 s, 3 aggregates over 1M rows) under k6 | p95, DB queries/s, Hikari pending, hit ratio |
| R02 | One client floods the API, everybody gets slow | An in-memory limiter counts per pod, so 3 pods allow 3× the limit; a DB counter is too slow | Rate limit: `INCR` + `EXPIRE` (fixed window), or a Lua token bucket / `ZSET` sliding window | 1 noisy k6 user + 5 normal users against `/api/orders` | p95 of the normal users, number of 429 responses |
| R03 | Users are logged out after a deploy or when a request hits another pod | Sessions live in one JVM's memory (sticky sessions, P034) | Spring Session on Redis (`spring-session-data-redis`) | 2 backend replicas behind Nginx, log in, kill one | logins lost: before vs after |
| R04 | The same scheduled job runs twice when there are 2 pods (double emails, double charges) | `@Scheduled` runs on every instance; a DB row lock is held for the whole job | Lock with `SET key token NX PX ttl` + release only with your own token (Lua), or ShedLock / Redisson (P121 covers the broken lock) | Nightly report job on 2 replicas | runs per schedule (2 → 1) |
| R05 | Double-clicked "Pay" or a retried request creates two orders | No uniqueness for "the same request"; a DB unique key only works if the client sends one | Idempotency key: `SET idem:{key} NX EX 86400`, store the first response, replay it | k6 sends the same POST twice in parallel | duplicate rows created (1 → 0) |
| R06 | "Views" or "likes" counter makes every request wait | All requests update **one** row: lock queue (hot row, P160) | `INCR` in Redis + flush to the DB every N seconds | `POST /products/1/view` with 50 users | p95, lock waits in `pg_stat_activity` |
| R07 | "Top 10 products right now" takes seconds | `GROUP BY` over 2.5M `order_item` rows on every page view | Sorted set: `ZINCRBY` on each sale, `ZREVRANGE 0 9` to read | Top sellers endpoint, SQL vs ZSET | p95 (seconds → ms) |
| R08 | Flash sale oversells: stock goes negative | Read-then-write races; `SELECT ... FOR UPDATE` serialises all buyers on one row | Atomic Lua "check and decrement" on `stock:{id}`; write the order afterwards | 200 users buy a product with 10 in stock | items sold vs stock, p95 |
| R09 | OTP / password-reset codes: table keeps growing, expiry checks are buggy | Needs a cleanup job; expiry is checked in code | Keys with TTL (`SET otp:{user} code EX 300`), attempt counter with `INCR` | OTP endpoints with expiry and 5-attempt limit | rows left behind, expiry correctness |
| R10 | "Unique visitors today" query is slow and grows forever | `COUNT(DISTINCT user_id)` over a big events table | HyperLogLog: `PFADD` / `PFCOUNT` (12 KB per counter, ~0.8% error) | Count unique customers per day across 1M orders | query time, memory, error % |
| R11 | Pods show different data after an update (P145) | Each pod has its own local cache; the evict runs on one pod only | Redis pub/sub message "evict key X" to all pods (or a shared Redis cache only) | 2 replicas with a Caffeine cache, update a price | stale reads after an update |
| R12 | Duplicate events: the same webhook or Kafka message is processed twice | At-least-once delivery; no record of what was handled | `SET seen:{eventId} NX EX` before processing | Replay the same Kafka message 3 times | side effects per message (3 → 1) |
| R13 | "Recently viewed" or activity feed slows the main DB | Insert + `ORDER BY ... LIMIT` per user on a busy table | Capped list: `LPUSH` + `LTRIM 0 19` | Recently viewed products per customer | p95, rows written |

**New problems that Redis brings** (practise them after the matching item above; most are already in the guide):
cache stampede P142 · penetration P143 · avalanche P144 · out of memory P146 · stale data after a deploy P147 ·
`KEYS *` / slow commands P148 · big or hot keys P149 · forgetting to evict P141 · Redis down = app down
(timeouts and a fallback to the DB, needs a test with Redis stopped).

---

## Part B · Elasticsearch

| # | Problem (what users see) | Why Postgres struggles | Elasticsearch feature | Reproduce here | Measure |
|---|---|---|---|---|---|
| E01 | Product search takes seconds and the results are in random order | `ILIKE '%term%'` can't use a B-tree index (P068): full scan; no relevance ranking | Inverted index, BM25 ranking, `multi_match` on name + description | Search 50k products by word (needs realistic product text) | p95; result quality on a fixed list of 10 queries |
| E02 | "iphne", "tshirt" or "mobile" find nothing | Exact matching only; no typo tolerance or synonyms | `fuzziness: AUTO`, synonym filter (`mobile, phone, smartphone`) | Fixed list of misspelled queries | % of queries that find the right product |
| E03 | Search box needs suggestions while typing, but each key press costs 300 ms | A prefix query per keystroke on a big table | `search_as_you_type` field / edge n-grams, or a completion suggester | Autocomplete endpoint + Angular search box (pairs with P197) | p95 per keystroke (target < 50 ms) |
| E04 | Filters with counts ("Phones (120)", price ranges) make the page slow | One `GROUP BY` per facet, each over the filtered result | One search request with `terms` and `range` aggregations | Category + price facets beside the search results | p95 page load, queries per page (N → 1) |
| E05 | Best-selling products are buried on page 3 | `ORDER BY` can't mix text relevance with popularity | `function_score` / `rank_feature`: text score × sales / rating | Add a `sales_count` field from `order_item` | position of known best sellers in the results |
| E06 | Support can't search orders by customer name, city or product | Needs joins across 4 tables + `LIKE`; slow and hard to extend | Denormalised `orders` index: one document per order with customer + items | Index 1M orders, search "Kabir Mumbai headphones" | p95, query complexity |
| E07 | Searching logs or the audit trail ("who changed order 42?") is slow | `LIKE` over 500k+ text rows; time-range + text together | Log or audit index with a date field, time-based indices | Index `audit_log` (realistic `details` needed) | p95 for text + time-range queries |
| E08 | Charts over months of data time out | Heavy SQL aggregates over 1M orders on every view | `date_histogram` + `sum` aggregations (or keep SQL with a materialised view: compare both) | Orders and revenue per day for a year | p95 per chart |
| E09 | Page 500 of the search results is very slow or fails | Deep `from/size` paging (like `OFFSET`, P069) | `search_after` + point in time (PIT); `max_result_window` | Page through all results of a broad query | time for page 1 vs page 500 |

**New problems that Elasticsearch brings** (each one is a good practice problem on its own):

| # | Problem | Fix |
|---|---|---|
| E10 | Search shows an old price or a deleted product: index out of sync with the DB | Don't write to DB + ES in one request (dual write). Use the outbox (`outbox_event` table already exists) or CDC, then a consumer updates ES |
| E11 | Changing a field mapping needs downtime | Reindex into a new index, then switch an **alias** with no downtime |
| E12 | A product saved a moment ago isn't found yet | Near real-time: `refresh_interval` (1 s default); don't force a refresh on every write; set the UI's expectations |
| E13 | Cluster slows down or goes red: mapping explosion, too many shards, heap pressure | Strict mappings (`dynamic: strict`), sensible shard count, `_cat` APIs and heap monitoring |
| E14 | Bulk indexing of 1M orders takes an hour | `_bulk` with batches of 1–5k docs, `refresh_interval: -1` and no replicas during the load |

---

## When you don't need them (try these first)

| Problem | Postgres / JVM fix | When Redis / ES still wins |
|---|---|---|
| Slow repeated reads (R01) | Missing index, smaller query, materialised view, local Caffeine cache | Several pods need the same cache, or the DB is the bottleneck |
| `LIKE '%term%'` (E01) | `pg_trgm` GIN index; `tsvector` full-text search | Typos, synonyms, ranking, facets, autocomplete all at once |
| Facets / charts (E04, E08) | Indexes + materialised views refreshed on a schedule | Many filter combinations, near real-time counts |
| Job runs twice (R04) | `pg_advisory_lock` or ShedLock with a JDBC table | No shared DB, or many short-lived locks |
| Queue of jobs | `SELECT ... FOR UPDATE SKIP LOCKED` | Very high throughput (or use the existing Kafka) |
| Hot counter (R06) | Batch the updates in memory, write every few seconds | Several pods add to the same counter |

Practising the Postgres version first and Redis/ES second gives two "after" numbers per problem and a stronger interview story.

---

## Lab: test them in the UI (branch `redis-es-lab`)

All 27 problems (R01–R13, E01–E14) are built on the branch **`redis-es-lab`** as one page,
**Redis & ES lab** (`/redis-es-lab`): each problem runs its broken and its fixed version on the server, on this project's
real data, and shows both results side by side. `main` stays clean; the branch is never merged.

```bash
git switch redis-es-lab
docker compose --profile search up -d --build        # core stack + Elasticsearch (~1 GB); first build ~2 min
# open http://localhost:4200/redis-es-lab
```

| Card | What you do | What you should see |
|---|---|---|
| R01–R13, E06–E14 | **Run both** | Broken column red ("Problem shows"), fixed column green ("Solved"), with the numbers |
| Search catalogue | **Set up search data** (once, ~20 s) | 1,00,000 products in Postgres and in Elasticsearch |
| Orders data (E06–E08) | **Index orders and audit events** (once, ~70 s) | 10,00,000 seeded orders in `lab-orders`, 3,00,000 generated audit events in Postgres and `lab-audit` |
| E01 | Search "bluetooth" | Same matches; ILIKE ~200 ms vs Elasticsearch ~15 ms, ranked |
| E02 | Click "couch", "headphnes", "mobile" | Broken finds 0, fixed finds sofas / headphones / smartphones |
| E03 | Type "zentro wireless" quickly | Broken sends one request per key (and lags), fixed sends 1–2 |
| E04 | Search "bluetooth" | Identical filter counts: 5 SQL queries (~950 ms) vs 1 request (~17 ms) |
| E05 | Click "headphones" | The best seller (19,982 sold) is missing from the broken top 10 and first in the fixed one |

R03, R04 and R11 simulate two pods inside the one backend JVM (each pod has its own memory); Redis is real. E10–E14 use
small indices of their own, so the main search index is never touched. E10's fixed side is real: outbox table → relay → Kafka topic
`lab.e10.product-changed` → `@KafkaListener` (retries, external versions); every 10th Elasticsearch write fails on purpose on both sides.
E06–E08 need the orders data (button on the page; the 1M orders come from the base seed, so run `seed` first if you reseeded).
The E06 broken run takes ~15 s (two 4-table joins, one after the other). Each run uses its own keys and rows, so run as often as you like. Without Elasticsearch the Redis cards still work and
the page shows the command to start it. Endpoints for k6 or curl: `POST /api/problems/r01/run?mode=broken|fixed` (same for
r02, r05, r07, r08, r10), `GET /api/problems/r01/stats?mode=`, `GET /api/problems/e01/search?q=&mode=` (e02, e04),
`GET /api/problems/e03/suggest?q=&mode=`, `GET /api/problems/e05/search?q=&mode=`, `POST /api/problems/{r03,r04,r06,r09,r11,r12,r13,e06,e07,e08,e09,e10,e11,e12,e13,e14}/run?mode=`,
`GET /api/problems/lab/status`, `POST /api/problems/lab/orders/setup`.

Measured on this laptop (2026-12-22):

| # | Broken | Fixed |
|---|---|---|
| R01 | p95 1.04 s, 24 DB aggregate runs for 24 requests | 6.3 ms p95 from Redis, 6 DB runs (the first concurrent wave: a stampede) |
| R02 | noisy client gets 300 of 450 through (3× the limit) | exactly 100 |
| R05 | 50 duplicate orders | 0 |
| R07 | p95 1.13 s | p95 23 ms, same top 10 |
| R08 | 146 orders for 10 items | 10 orders |
| R10 | 914 ms | 27 ms, 4.3 MB, 0.44% error |
| E01 | 213 ms | 17 ms |
| E02 | "couch" → 0 results | 3,186 sofas |
| E03 | ~65 ms × every key press | ~13 ms × 1 request |
| E04 | 954 ms, 5 queries | 17 ms, 1 request |
| R03 | 157 of 200 users logged out after a restart | 0 |
| R04 | job ran 10 times for 5 schedules | 5, and after a crashed owner the TTL freed the lock |
| R06 | p95 432 ms (1,000 updates on one row) | p95 31 ms, 1 flush |
| R09 | all 1,000 guesses checked, 50 expired codes accepted | 750 blocked, 0 accepted, nothing left behind |
| R11 | 100 of 200 reads stale | 0 (evictions in ~2 ms) |
| R12 | 300 emails for 100 events | 100 |
| R13 | p95 61 ms, +5,000 rows per run | p95 35 ms, 0 rows |
| E05 | best seller not in the top 10 | position 1 |
| E09 | page 199 141 ms, page 201 fails | ~15–25 ms per page, any depth |
| E11 | 210 of 228 searches failed or empty | 0 |
| E12 | 20 docs/s with refresh=true | ~3,600 docs/s, save still visible (wait_for) |
| E14 | 86 docs/s (~19 min for 1,00,000) | 4,425 docs/s (~23 s) |
| E06 | ~5–8 s per search (4-table join + ILIKE) | ~20 ms, the same 22,481 / 2,204 orders |
| E07 | p95 1.13 s; "order 42" returns 554 rows, 549 about other orders | p95 265 ms; 5 rows, 0 wrong |
| E08 | p95 1.78 s per chart view | p95 31 ms, same 366 days and revenue |
| E10 | 10 of 100 products show an old price (20 writes lost) | 0; 22 retries, search up to date after ~6–7 s |
| E13 | 1,892 of 2,001 docs rejected (1,000-field limit), yellow, typo became a field | 0 rejected, 3 fields, green, typo rejected |

## Implementation plan

**Done (docs + UI):** the guide and tracker files above, shown in the app next to the 200 problems. Nothing else in the
stack changed.

**Decisions** (my defaults, 2026-12-22; say if you want any changed):

| Question | Decision | Why |
|---|---|---|
| Numbering | Separate **R01–R13 / E01–E14**, own tracker file | The 200-problem guide and its progress stay untouched |
| Elasticsearch or OpenSearch | **Elasticsearch 8.x** | Spring Boot 3.5 manages its client; Spring Data Elasticsearch support |
| Kibana | **Not by default**: curl / REST (`_cat`, `_search`) and Grafana | Saves ~1 GB of RAM; can be added to the same profile later |
| Scope | All 27 documented; build them **one by one**, like the P-problems | Same workflow as P001 |
| Two backend replicas (R03, R04, R11) | Added **when the first of those problems starts** | Not needed for anything before that |

**1. Elasticsearch setup** ✅ done on `redis-es-lab` (compose profile `search`, catalogue generator, bulk indexing)
- Compose service `elasticsearch` in a profile `search` (single node, security off locally, heap 512 MB, port and heap from `.env`).
  Start only when needed: `docker compose --profile search up -d`.
- `spring-boot-starter-data-elasticsearch`. The ES health check must not make the backend's readiness fail when the
  profile isn't running.
- **Realistic catalogue seed** `scripts/seed/search-catalog.sql`: product names, brands, descriptions and categories from
  word lists (fixed `setseed`, so the same data every run), in its own table so the base seed and other problems' numbers don't change.
- Optional: Redis exporter and ES metrics in Prometheus/Grafana, so cache hit ratio and heap show up next to the k6 numbers.

**2. Suggested order**
1. **R01** cache (biggest measured win today, Redis is already running) → then P142–P144 on top of it.
2. **R02** rate limit, **R05** idempotency, **R08** flash sale: atomic operations and Lua.
3. **R04** lock, **R03** sessions, **R11** pub/sub: need 2 backend replicas.
4. Elasticsearch setup → **E01** search (after the Postgres `pg_trgm` version, P068) → **E02** typos/synonyms → **E03** autocomplete → **E04** facets.
5. **E10** sync via the outbox → **E11** alias reindex → **E14** bulk → **E06** order search → the rest.

**3. Per problem:** same workflow as P001 (`docs/05`): broken branch → k6 script `load-tests/r01.js` → fixed branch →
before/after on the Load tests page → update the row in `redis-es-tracker.csv`.
