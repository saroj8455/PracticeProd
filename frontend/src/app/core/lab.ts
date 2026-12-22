/** Redis & Elasticsearch lab (branch redis-es-lab): API shapes and the problems shown on /redis-es-lab. */

export type LabMode = 'broken' | 'fixed';

export interface LabMetric { label: string; value: string; }

/** POST /api/problems/rNN/run?mode= */
export interface LabRun { problem: string; mode: LabMode; ok: boolean; summary: string; metrics: LabMetric[]; }

export interface LabHit { id: number; name: string; brand: string; category: string; price: number; salesCount: number; }
export interface LabBucket { key: string; count: number; }

/** GET /api/problems/e0N/search?q=&mode= */
export interface SearchRun {
  problem: string; mode: LabMode; engine: string; millis: number; queries: number; total: number;
  hits: LabHit[]; facets: Record<string, LabBucket[]> | null; note: string | null;
}

/** GET /api/problems/e03/suggest?q=&mode= */
export interface Suggestions { mode: LabMode; millis: number; names: string[]; }

export interface LabService { up: boolean; version: string | null; detail: string | null; }
export interface SetupProgress {
  state: 'idle' | 'running' | 'done' | 'failed'; phase: string | null; done: number; total: number;
  message: string | null; seconds: number | null;
}
export interface LabStatus {
  redis: LabService; elasticsearch: LabService;
  catalog: { rows: number; indexed: number; setup: SetupProgress };
  /** E06-E08: lab-orders and lab-audit */
  orders: { orders: number; audit: number; setup: SetupProgress };
}

/** a problem with a Run broken / Run fixed card */
export interface RunProblem { id: string; title: string; idea: string; watch: string; }
export type RedisProblem = RunProblem;

export const REDIS_PROBLEMS: RedisProblem[] = [
  { id: 'R01', title: 'Same slow reads hit the database again and again',
    idea: 'Broken: every request runs the dashboard aggregates over 1M orders. Fixed: cache-aside in Redis with a 30 s TTL.',
    watch: 'Database runs and the latency of requests served from Redis.' },
  { id: 'R02', title: 'One client floods the API',
    idea: 'Limit 100 requests/minute per client, 3 pods. Broken: each pod counts in its own memory. Fixed: one INCR counter in Redis.',
    watch: 'How many requests the noisy client gets through.' },
  { id: 'R03', title: 'Users are logged out after a deploy',
    idea: '200 users on 2 pods (no sticky sessions), then pod 1 restarts. Broken: sessions in pod memory. Fixed: sessions in Redis (what Spring Session does).',
    watch: 'Users logged out.' },
  { id: 'R04', title: 'A scheduled job runs twice with two pods',
    idea: 'The nightly report fires 5 times on 2 pods; in run 3 the lock owner crashes. Broken: no lock. Fixed: SET NX PX + token, TTL frees a crashed lock.',
    watch: 'Job runs per schedule, and run 4 after the crash.' },
  { id: 'R05', title: 'A double click creates two orders',
    idea: '50 orders, each POSTed twice at the same moment. Broken: check the table, then insert. Fixed: claim the key with SET NX.',
    watch: 'Duplicate orders.' },
  { id: 'R06', title: 'A view counter makes every request wait',
    idea: '1,000 views of one product, 40 at a time. Broken: UPDATE views = views + 1 on one row. Fixed: INCR in Redis, one flush to the row.',
    watch: 'p95 latency and that no view is lost.' },
  { id: 'R07', title: '"Top 10 products" takes seconds',
    idea: 'Broken: GROUP BY over 2.5M order items per request. Fixed: a sorted set, read with ZREVRANGE.',
    watch: 'p95 latency, and that both give the same top 10.' },
  { id: 'R08', title: 'A flash sale oversells',
    idea: '10 in stock, 200 buyers. Broken: read stock, then write stock − 1. Fixed: an atomic Lua check-and-decrement.',
    watch: 'Orders created vs stock.' },
  { id: 'R09', title: 'OTP codes expire wrongly and can be guessed',
    idea: '50 codes (2 s in the lab), 20 wrong guesses each, then the right code after expiry. Broken: codes in a table. Fixed: TTL keys + INCR attempt limit.',
    watch: 'Guesses blocked, expired codes accepted, rows left behind.' },
  { id: 'R10', title: '"Unique customers per day" is slow',
    idea: 'Broken: COUNT(DISTINCT) over 1M orders. Fixed: one HyperLogLog per day (12 KB each, ~1% error).',
    watch: 'Query time, memory and the error.' },
  { id: 'R11', title: 'Pods show different data after an update',
    idea: '2 pods cache 20 prices; pod A changes them. Broken: only pod A evicts. Fixed: an evict message on a Redis pub/sub channel to every pod.',
    watch: 'Stale reads.' },
  { id: 'R12', title: 'The same event is processed twice',
    idea: '100 payment events, each delivered 3 times (at-least-once). Broken: every delivery sends the email. Fixed: SET NX on the event id first.',
    watch: 'Emails sent.' },
  { id: 'R13', title: '"Recently viewed" writes load the database',
    idea: '500 customers view 10 products each. Broken: INSERT + ORDER BY in a table that only grows. Fixed: LPUSH + LTRIM + LRANGE in one Lua call.',
    watch: 'Rows written and the size of the table.' },
];

/** Elasticsearch problems shown as run cards (they need Elasticsearch; E11/E12/E14 use small indices of their own) */
export const ES_RUN_PROBLEMS: RunProblem[] = [
  { id: 'E09', title: 'Page 200 is slow, page 201 fails',
    idea: 'All products by price, 50 per page. Broken: from + size (limit 10,000 hits). Fixed: search_after with a point in time.',
    watch: 'Time per page as you go deeper, and page 201.' },
  { id: 'E11', title: 'Changing a mapping needs downtime',
    idea: 'Rebuild a 20,000-product index while a user searches every 20 ms. Broken: delete and recreate. Fixed: build v2 next to v1, switch the alias.',
    watch: 'Searches that failed or found nothing.' },
  { id: 'E12', title: 'A product saved a moment ago isn\'t found',
    idea: 'Import 200 products, then a user saves one and searches for it. Broken: refresh=true on every write. Fixed: bulk import, refresh=wait_for only on the save.',
    watch: 'Import speed and refreshes; the save is found in both.' },
  { id: 'E14', title: 'Bulk indexing takes an hour',
    idea: '1,000 products into a fresh index. Broken: one request per document. Fixed: _bulk with refresh off during the load.',
    watch: 'Docs per second and the time for the full catalogue.' },
];

/** Elasticsearch in production: E10 and E13 build their own small index */
export const ES_OPS_PROBLEMS: RunProblem[] = [
  { id: 'E10', title: 'Search shows an old price',
    idea: '200 price changes, every 10th Elasticsearch write fails. Broken: write Postgres, then Elasticsearch. Fixed: outbox row in the same transaction → Kafka → consumer with retries and versions.',
    watch: 'Products where search and the database disagree.' },
  { id: 'E13', title: 'The cluster slows down or turns yellow',
    idea: '2,000 products with seller-made attribute keys, plus one typo field. Broken: dynamic mapping, 10 shards + replicas on one node. Fixed: strict mapping, one flattened field, 1 shard.',
    watch: 'Rejected documents, fields in the mapping and index health.' },
];

/** need the orders setup (1M orders + 3,00,000 audit events indexed) */
export const ORDER_PROBLEMS: RunProblem[] = [
  { id: 'E06', title: 'Support can\'t search orders by customer, city or product',
    idea: 'Two support searches over 1M orders. Broken: 4-table join + ILIKE per word. Fixed: one document per order with customer and products embedded.',
    watch: 'Time per search and that both find the same orders.' },
  { id: 'E07', title: 'Searching the audit trail is slow and wrong',
    idea: '"What happened to order 42 in the last 30 days?" 60 searches. Broken: ILIKE \'%order 42%\' (also finds order 420, 4211…). Fixed: match_phrase + date range.',
    watch: 'p95 latency and rows about another order.' },
  { id: 'E08', title: 'A year of revenue per day is slow to chart',
    idea: '20 dashboard views, 4 at a time. Broken: GROUP BY day over 1M orders each time. Fixed: date_histogram + sum (request cache for repeats).',
    watch: 'p95 latency and that the numbers match SQL.' },
];

export interface SearchProblem {
  id: 'E01' | 'E02' | 'E04' | 'E05'; title: string; idea: string; presets: string[]; placeholder: string; facets: boolean;
}

export const SEARCH_PROBLEMS: SearchProblem[] = [
  { id: 'E01', title: 'Product search is slow and unranked', facets: false, placeholder: 'Search 1,00,000 products',
    idea: "Broken: Postgres ILIKE '%term%' (full scan, whole phrase only, ordered by id). Fixed: Elasticsearch multi_match, ranked by relevance.",
    presets: ['noise cancellation', 'wireless headphones', 'stainless steel', 'cotton'] },
  { id: 'E02', title: 'Typos and other words find nothing', facets: false, placeholder: 'Try a typo or another word',
    idea: 'Broken: exact words only. Fixed: the same index with a synonym analyzer and fuzziness AUTO.',
    presets: ['headphnes', 'mobile', 'tshirt', 'couch', 'sneekers', 'laptp'] },
  { id: 'E04', title: 'Filters with counts make the page slow', facets: true, placeholder: 'Search, or leave empty for all',
    idea: 'Broken: hits + count + one GROUP BY per filter = 5 SQL queries. Fixed: one Elasticsearch request with aggregations.',
    presets: ['bluetooth', 'battery', 'steel', ''] },
  { id: 'E05', title: 'Best sellers are buried below weak matches', facets: false, placeholder: 'Search, e.g. headphones',
    idea: 'Broken: text relevance only (many products match equally well, so the order is arbitrary). Fixed: function_score × log(1 + sales).',
    presets: ['headphones', 'smartphone', 'sofa', 'yoga mat'] },
];
