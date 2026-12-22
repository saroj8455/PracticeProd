# Redis & Elasticsearch: 27 Production Problems They Solve

Dec 22, 2026 · PracticeProd

## How to practise these problems

These are problems where the usual production answer is **Redis** (shared, in-memory, atomic) or **Elasticsearch** (search engine with an inverted index and aggregations). Same rule as the 200-problem guide: build the broken version, measure it, fix it, measure again.

### Format of every problem

- **Symptom:** what users or monitoring see first
- **Root cause:** why Postgres or a single JVM can't cope
- **Fix:** the Redis or Elasticsearch feature, with a snippet
- **Verify:** the number that proves it
- **Practice:** how to reproduce it with this project's data

### Before you start

1. **Try the plain fix first.** A missing index, a materialised view, a local Caffeine cache or `pg_trgm` often solve it. Bring in Redis or Elasticsearch when that stops scaling, and show it with numbers. The 200-problem guide already covers Redis failures (P141–P150), the distributed lock (P121) and `LIKE` search (P068).
2. **Redis** is already running in Docker (7.4, `allkeys-lru`, 256 MB). Spring Data Redis is on the classpath; caching is off on `main`.
3. **Elasticsearch** runs as an optional compose profile (`search`, single node, ~1 GB) on the `redis-es-lab` branch, with a generated catalogue of 1,00,000 realistic products: the base seed's product text is random, so search quality can't be shown on it.
4. **Try them in the browser:** R01, R02, R05, R07, R08, R10 and E01–E04 are built on the branch `redis-es-lab`, on the page **Redis & ES lab** (`/redis-es-lab`): broken and fixed side by side. How to start it: `docs/07-redis-elasticsearch-problems.md`.
5. **IDs:** R01–R13 (Redis) and E01–E14 (Elasticsearch). Branches as usual, from `main`: `r01-the-same-slow-reads-broken` → `r01-the-same-slow-reads-fixed` (each problem page shows its names). Progress goes in `redis-es-tracker.csv`.

## 1. Redis (R01–R13)

### R01 · The same slow reads hit the database again and again (Prod · Medium · Cache-aside)

**Symptom:** The dashboard takes about 1 s at p95 with 5 users and gets worse as users are added; the Hikari pool is full. **Root cause:** Every request re-runs the same aggregates over 1M orders, although the answer changes only a few times a minute. **Fix:** Cache-aside in Redis with a TTL, shared by all pods.

```java
@Cacheable(cacheNames = "dashboardStats", key = "'all'")
public DashboardStats stats() { ... }

// spring.cache.type=redis, spring.cache.redis.time-to-live=30s, JSON values (GenericJackson2JsonRedisSerializer)
```

**Verify:** p95 drops from ~1 s to a few ms, DB queries/s drop, cache hit ratio > 95% (`keyspace_hits` / `keyspace_misses`). **Practice:** k6 on `/api/dashboard/stats` with 20 users, before and after. Then break it on purpose with P142 (stampede) and P144 (avalanche).

### R02 · One client floods the API and everybody gets slow (Prod · Medium · Rate limiting)

**Symptom:** One script sends thousands of requests and normal users time out. **Root cause:** An in-memory limiter counts per pod, so 3 pods allow 3× the limit; a counter in Postgres is a hot row. **Fix:** A shared counter in Redis: fixed window with `INCR` + `EXPIRE`, or a sliding window with a sorted set.

```java
long n = redis.opsForValue().increment("rl:" + clientId + ":" + epochMinute);
if (n == 1) redis.expire("rl:" + clientId + ":" + epochMinute, Duration.ofMinutes(1));
if (n > 100) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
```

**Verify:** normal users' p95 stays flat while the noisy client gets 429 responses. **Practice:** k6 with 1 noisy user (no sleep) and 5 normal users on `/api/orders`.

### R03 · Users are logged out after a deploy or on another pod (Prod · Medium · Spring Session)

**Symptom:** Users lose their login or cart when a pod restarts or the load balancer picks another pod. **Root cause:** The HTTP session lives in one JVM's memory (sticky sessions only hide it, P034). **Fix:** Store sessions in Redis with `spring-session-data-redis`; keep them small.

```yaml
spring.session.redis.namespace: practiceprod:session
server.servlet.session.timeout: 30m
```

**Verify:** sessions lost after killing one pod: before > 0, after 0. **Practice:** 2 backend replicas behind Nginx, log in, stop one replica, refresh.

### R04 · A scheduled job runs twice when there are two pods (Prod · Medium · Distributed lock)

**Symptom:** Customers get the same email twice; a nightly report is written twice. **Root cause:** `@Scheduled` runs on every instance. **Fix:** Take a lock in Redis with a token and a TTL, release it only if you still own it (or use ShedLock with its Redis provider). P121 covers the broken lock.

```java
Boolean got = redis.opsForValue().setIfAbsent("lock:report", token, Duration.ofMinutes(5));
if (Boolean.TRUE.equals(got)) try { runReport(); } finally { releaseIfOwner("lock:report", token); } // Lua compare-and-delete
```

**Verify:** runs per schedule: 2 → 1, also when one pod is killed mid-run (the TTL frees the lock). **Practice:** a scheduled job on the problem branch, 2 replicas.

### R05 · A double click or a retry creates two orders (Prod · Medium · Idempotency key)

**Symptom:** Two identical orders or payments a few milliseconds apart. **Root cause:** Nothing marks "this request was already handled"; client retries and double clicks are normal. **Fix:** The client sends an `Idempotency-Key`; the server claims it in Redis with `SET NX` and stores the first response for replays (see also P098, P200).

```java
boolean first = Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("idem:" + key, "PENDING", Duration.ofHours(24)));
if (!first) return storedResponseOr409(key);
```

**Verify:** duplicate rows created: before > 0, after 0. **Practice:** k6 sends the same POST twice in parallel, 100 times.

### R06 · A view or like counter makes every request wait (Prod · Medium · Atomic counter)

**Symptom:** Opening a popular product gets slow under load; lock waits in `pg_stat_activity`. **Root cause:** Every request runs `UPDATE product SET views = views + 1` on the same row (hot row, P160). **Fix:** `INCR` in Redis on each view; a scheduled job writes the totals to Postgres every few seconds.

```java
redis.opsForValue().increment("views:product:" + id);
// every 10 s: GETDEL each key and UPDATE ... SET views = views + :delta
```

**Verify:** p95 and lock waits before vs after, final DB total = number of requests sent. **Practice:** 50 users viewing product 1.

### R07 · "Top 10 products right now" takes seconds (Prod · Medium · Sorted set)

**Symptom:** A best-sellers widget is the slowest part of the home page. **Root cause:** `GROUP BY` + `ORDER BY` over 2.5M `order_item` rows on every request. **Fix:** Keep the ranking up to date in a sorted set; read the top N in O(log n).

```java
redis.opsForZSet().incrementScore("top:products", productId, quantity);   // on each sale
redis.opsForZSet().reverseRangeWithScores("top:products", 0, 9);          // read
```

**Verify:** p95 seconds → ms; the top 10 matches the SQL result. **Practice:** top-sellers endpoint, SQL version vs sorted set, filled once from `order_item`.

### R08 · A flash sale oversells: stock goes negative (Prod · Hard · Lua script)

**Symptom:** 10 items in stock, 14 sold. **Root cause:** Read-then-write races between requests; `SELECT ... FOR UPDATE` is correct but makes all buyers queue on one row (P041). **Fix:** Check and decrement stock in one atomic Lua script in Redis, then create the order.

```lua
local s = tonumber(redis.call('GET', KEYS[1]) or '0')
if s < tonumber(ARGV[1]) then return -1 end
return redis.call('DECRBY', KEYS[1], ARGV[1])
```

**Verify:** items sold never exceed stock; p95 compared with the `FOR UPDATE` version. **Practice:** 200 users buy a product with 10 in stock.

### R09 · OTP and reset codes pile up and expire wrongly (Prod · Easy · TTL keys)

**Symptom:** An OTP table with millions of old rows; codes that work after 10 minutes; brute force of 6-digit codes. **Root cause:** Expiry checked in code, cleanup by a job that is late or broken, no attempt limit. **Fix:** One key per code with a TTL, plus an attempt counter.

```java
redis.opsForValue().set("otp:" + userId, code, Duration.ofMinutes(5));
if (redis.opsForValue().increment("otp:tries:" + userId) > 5) throw locked();
```

**Verify:** expired codes rejected, 6th wrong try blocked, nothing left behind. **Practice:** OTP request/verify endpoints with a test that waits past the TTL.

### R10 · "Unique visitors today" is slow and keeps growing (Prod · Medium · HyperLogLog)

**Symptom:** The unique-users chart gets slower every week. **Root cause:** `COUNT(DISTINCT user_id)` scans and sorts a big events table. **Fix:** One HyperLogLog per day: 12 KB, about 0.8% error.

```java
redis.opsForHyperLogLog().add("uv:" + LocalDate.now(), customerId);
long uniques = redis.opsForHyperLogLog().size("uv:2026-12-22");
```

**Verify:** query time and memory vs SQL, error % against the exact count. **Practice:** unique customers per day over the 1M seeded orders.

### R11 · Pods show different data after an update (Prod · Medium · Pub/Sub)

**Symptom:** After a price change, some requests show the old price for minutes. **Root cause:** Each pod has its own local cache; the eviction ran only on the pod that handled the update (P145). **Fix:** Publish "evict key X" on a Redis channel; every pod listens and evicts. Or use the shared Redis cache only.

```java
redis.convertAndSend("cache-evict", "product:" + id);
// each pod: a MessageListener on "cache-evict" calls localCache.invalidate(key)
```

**Verify:** stale reads after an update: before > 0, after 0. **Practice:** 2 replicas with a Caffeine cache, update a product, read it from both.

### R12 · The same event or webhook is processed twice (Prod · Medium · Dedupe key)

**Symptom:** Double emails or double stock updates after a consumer restart. **Root cause:** Kafka and webhooks deliver at least once; the consumer keeps no record of what it handled. **Fix:** Claim each event id with `SET NX` and a TTL before processing (or store it in the same DB transaction for money).

```java
if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("seen:" + eventId, "1", Duration.ofDays(3)))) return; // duplicate
```

**Verify:** side effects per message: 3 → 1 when the same message is replayed 3 times. **Practice:** a Kafka consumer on the branch, replay an offset.

### R13 · "Recently viewed" writes slow down the main database (Prod · Easy · Capped list)

**Symptom:** A busy `recently_viewed` table with constant inserts and deletes. **Root cause:** Insert + `ORDER BY ... LIMIT 20` + cleanup per view, for data nobody needs to keep. **Fix:** A capped Redis list per customer.

```java
redis.opsForList().leftPush("recent:" + customerId, productId);
redis.opsForList().trim("recent:" + customerId, 0, 19);
```

**Verify:** p95 and DB writes/s before vs after. **Practice:** view random products as 1,000 customers with k6.

## 2. Elasticsearch: search features (E01–E09)

### E01 · Product search is slow and returns results in random order (Prod · Medium · Full-text search)

**Symptom:** Search takes seconds and the best match is on page 3. **Root cause:** `ILIKE '%term%'` can't use a B-tree index (P068) and has no idea of relevance. **Fix:** Index products in Elasticsearch and use `multi_match` with BM25 ranking, name boosted over description.

```json
{ "query": { "multi_match": { "query": "wireless headphones", "fields": ["name^3", "description"] } } }
```

**Verify:** p95 vs `ILIKE` and vs `pg_trgm`; result quality on a fixed list of 10 queries. **Practice:** search catalogue seed (realistic names and descriptions), Spring Data Elasticsearch repository.

### E02 · Typos and other words for the same thing find nothing (Prod · Medium · Fuzzy + synonyms)

**Symptom:** "headphnes", "tshirt" or "mobile" return no results; users leave. **Root cause:** Exact token matching only. **Fix:** `fuzziness: AUTO` for typos, a synonym filter in the analyzer (`mobile, phone, smartphone`).

```json
"filter": { "my_synonyms": { "type": "synonym_graph", "synonyms": ["mobile, phone, smartphone", "tshirt, t-shirt, tee"] } }
```

**Verify:** % of a fixed list of misspelled or synonym queries that find the right product: before vs after. **Practice:** add the analyzer, reindex (E11), rerun the list.

### E03 · Autocomplete costs 300 ms per keystroke (Prod · Medium · Search-as-you-type)

**Symptom:** Suggestions lag behind typing; the DB is hit on every key press. **Root cause:** A prefix `LIKE` query per keystroke on a big table. **Fix:** A `search_as_you_type` field (edge n-grams at index time), plus debounce in Angular (P197).

```json
"name": { "type": "search_as_you_type" }
{ "query": { "multi_match": { "query": "wirel hea", "type": "bool_prefix", "fields": ["name", "name._2gram", "name._3gram"] } } }
```

**Verify:** p95 per keystroke < 50 ms, requests per typed word. **Practice:** autocomplete endpoint + a Material autocomplete box.

### E04 · Filters with counts make the search page slow (Prod · Medium · Aggregations)

**Symptom:** "Category (count)" and price-range filters take longer than the search itself. **Root cause:** One `GROUP BY` per filter group, each over the filtered result. **Fix:** One search request with `terms` and `range` aggregations next to the hits.

```json
"aggs": { "category": { "terms": { "field": "category" } },
          "price": { "range": { "field": "price", "ranges": [ { "to": 1000 }, { "from": 1000, "to": 5000 }, { "from": 5000 } ] } } }
```

**Verify:** queries per page N → 1, p95 per page. **Practice:** category + price filters beside the search results.

### E05 · Best sellers are buried below weak matches (Prod · Medium · Relevance tuning)

**Symptom:** A product that sells 100× more is ranked below a rarely bought one. **Root cause:** Text score only; `ORDER BY` can't mix text relevance with popularity. **Fix:** `function_score` (or a `rank_feature` field) that boosts by sales count.

```json
{ "query": { "function_score": { "query": { "match": { "name": "headphones" } },
  "field_value_factor": { "field": "sales_count", "modifier": "log1p" }, "boost_mode": "multiply" } } }
```

**Verify:** position of known best sellers in the top 10: before vs after. **Practice:** add `sales_count` from `order_item` when indexing.

### E06 · Support can't search orders by customer, city or product (Prod · Hard · Denormalised index)

**Symptom:** "Find Kabir's order from Mumbai with headphones" needs 4 joins and `LIKE`; it times out. **Root cause:** Normalised tables are good for writes, bad for free-text search across them. **Fix:** One document per order with the customer and items embedded.

```json
{ "orderId": 42, "status": "PAID", "customer": { "name": "Kabir Shah", "city": "Mumbai" },
  "items": [ { "product": "Wireless Headphones" } ], "total": 2499, "createdAt": "2026-12-01T10:15:00+05:30" }
```

**Verify:** p95 vs the SQL join; query stays simple when a new field is added. **Practice:** bulk index the 1M orders (E14), search from the orders page.

### E07 · Searching the audit trail or logs is slow (Prod · Medium · Time-based index)

**Symptom:** "Who changed order 42 last week?" takes a minute. **Root cause:** `LIKE` over 500k+ text rows combined with a time range. **Fix:** An audit index with a `date` field and text fields; time-based indices with rollover for big volumes.

```json
{ "query": { "bool": { "must": { "match": { "details": "order 42" } },
  "filter": { "range": { "createdAt": { "gte": "now-7d" } } } } } }
```

**Verify:** p95 for text + time range queries, SQL vs Elasticsearch. **Practice:** index `audit_log` with realistic `details` text from the problem's seed.

### E08 · Charts over months of data time out (Prod · Medium · Date histogram)

**Symptom:** The revenue-per-day chart for a year times out. **Root cause:** Heavy SQL aggregates over 1M orders on every view. **Fix:** `date_histogram` + `sum` aggregations. Also try a Postgres materialised view and compare.

```json
"aggs": { "per_day": { "date_histogram": { "field": "createdAt", "calendar_interval": "day", "time_zone": "Asia/Kolkata" },
  "aggs": { "revenue": { "sum": { "field": "total" } } } } }
```

**Verify:** p95 per chart: SQL vs materialised view vs Elasticsearch. **Practice:** orders index from E06, a chart on the dashboard.

### E09 · Page 500 of the search results is slow or fails (Prod · Medium · search_after)

**Symptom:** Deep pages slow down, then fail with "Result window is too large". **Root cause:** `from` + `size` makes every shard collect and sort `from + size` hits (like `OFFSET`, P069); the limit is 10,000. **Fix:** `search_after` with a point in time (PIT) and a tiebreaker sort.

```json
{ "size": 50, "pit": { "id": "...", "keep_alive": "1m" }, "sort": [ { "createdAt": "desc" }, { "_shard_doc": "asc" } ],
  "search_after": [ 1733030400000, 4294967298 ] }
```

**Verify:** page 1 vs page 500 time: grows with `from`, constant with `search_after`. **Practice:** "load more" over all results of a broad query.

## 3. Elasticsearch in production (E10–E14)

### E10 · Search shows an old price or a deleted product (Prod · Hard · Outbox sync)

**Symptom:** The product page says ₹999, search says ₹1,299. **Root cause:** Dual write: the app writes Postgres and then Elasticsearch; one of them fails or they run in a different order. **Fix:** Write the change and an `outbox_event` row in one DB transaction; a relay publishes to Kafka; a consumer updates Elasticsearch (idempotent, versioned by `updated_at`).

```java
@Transactional
public void changePrice(long id, BigDecimal price) { product.setPrice(price); outbox.save(OutboxEvent.of("ProductChanged", id)); }
```

**Verify:** mismatches between DB and index after a run with injected failures: before > 0, after 0. **Practice:** kill Elasticsearch in the middle of a k6 update run, then compare.

### E11 · Changing a field mapping needs downtime (Prod · Medium · Reindex + alias)

**Symptom:** A new analyzer (E02) means deleting the index; search is empty while it rebuilds. **Root cause:** Field mappings can't be changed in place, and the app points at the real index name. **Fix:** The app always uses an alias; build `products_v2`, reindex, then switch the alias in one atomic call.

```json
POST _aliases
{ "actions": [ { "remove": { "index": "products_v1", "alias": "products" } }, { "add": { "index": "products_v2", "alias": "products" } } ] }
```

**Verify:** failed or empty searches during the switch: before > 0, after 0 (k6 searching throughout). **Practice:** reindex 50k products while k6 searches.

### E12 · A product saved a moment ago can't be found (Prod · Easy · Refresh interval)

**Symptom:** A test or a user saves a product and the search right after doesn't show it. **Root cause:** Elasticsearch is near real-time: new documents become searchable after the next refresh (1 s by default). The wrong fix is `refresh=true` on every write, which kills indexing speed. **Fix:** Accept ~1 s, use `refresh=wait_for` only where the UI needs it, and read your own write from the DB.

```java
IndexQuery q = new IndexQueryBuilder().withObject(doc).build();
operations.index(q, IndexCoordinates.of("products")); // default: visible within refresh_interval
```

**Verify:** indexing throughput with `refresh=true` vs default; flaky test fixed. **Practice:** a test that saves and searches immediately.

### E13 · The cluster slows down or turns red (Prod · Hard · Mappings and shards)

**Symptom:** Heap close to 100%, slow searches, cluster status yellow or red. **Root cause:** Dynamic mapping creates a field for every new JSON key (mapping explosion), too many small shards, no replicas on a single node. **Fix:** `dynamic: strict` mappings, a sensible number of shards, monitor heap and status.

```json
PUT products_v2
{ "mappings": { "dynamic": "strict", "properties": { "name": { "type": "text" }, "price": { "type": "scaled_float", "scaling_factor": 100 } } } }
```

**Verify:** field count and heap before vs after; `_cluster/health` green or yellow (single node). **Practice:** index documents with random keys, watch `_cat/indices` and the mapping grow.

### E14 · Bulk indexing 1M orders takes an hour (Prod · Medium · Bulk API)

**Symptom:** The first full index build (or a reindex) runs for an hour. **Root cause:** One HTTP request per document, refresh after each batch, replicas copying everything during the load. **Fix:** `_bulk` in batches of 1–5k, `refresh_interval: -1` and 0 replicas during the load, restore both afterwards.

```java
operations.bulkIndex(batchOf2000, IndexCoordinates.of("orders_v1"));
// before: PUT orders_v1/_settings { "index": { "refresh_interval": "-1", "number_of_replicas": 0 } }
```

**Verify:** documents per second and total time: one-by-one vs bulk. **Practice:** index the 1M seeded orders for E06.

---

All 27 problems are above. Start with R01 (Redis is already running); the Elasticsearch problems need the one-time setup described at the top. Log each one in the Redis & Elasticsearch tracker with its before/after numbers.
