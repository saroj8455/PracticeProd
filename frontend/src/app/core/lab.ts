/** Redis & Elasticsearch lab (branch redis-es-lab): API shapes and the problems shown on /redis-es-lab. */

export type LabMode = 'broken' | 'fixed';

export interface LabMetric { label: string; value: string; }

/** POST /api/problems/rNN/run?mode= */
export interface LabRun { problem: string; mode: LabMode; ok: boolean; summary: string; metrics: LabMetric[]; }

export interface LabHit { id: number; name: string; brand: string; category: string; price: number; }
export interface LabBucket { key: string; count: number; }

/** GET /api/problems/e0N/search?q=&mode= */
export interface SearchRun {
  problem: string; mode: LabMode; engine: string; millis: number; queries: number; total: number;
  hits: LabHit[]; facets: Record<string, LabBucket[]> | null;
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
}

export interface RedisProblem { id: string; title: string; idea: string; watch: string; }

export const REDIS_PROBLEMS: RedisProblem[] = [
  { id: 'R01', title: 'Same slow reads hit the database again and again',
    idea: 'Broken: every request runs the dashboard aggregates over 1M orders. Fixed: cache-aside in Redis with a 30 s TTL.',
    watch: 'Database runs and the latency of requests served from Redis.' },
  { id: 'R02', title: 'One client floods the API',
    idea: 'Limit 100 requests/minute per client, 3 pods. Broken: each pod counts in its own memory. Fixed: one INCR counter in Redis.',
    watch: 'How many requests the noisy client gets through.' },
  { id: 'R05', title: 'A double click creates two orders',
    idea: '50 orders, each POSTed twice at the same moment. Broken: check the table, then insert. Fixed: claim the key with SET NX.',
    watch: 'Duplicate orders.' },
  { id: 'R07', title: '"Top 10 products" takes seconds',
    idea: 'Broken: GROUP BY over 2.5M order items per request. Fixed: a sorted set, read with ZREVRANGE.',
    watch: 'p95 latency, and that both give the same top 10.' },
  { id: 'R08', title: 'A flash sale oversells',
    idea: '10 in stock, 200 buyers. Broken: read stock, then write stock − 1. Fixed: an atomic Lua check-and-decrement.',
    watch: 'Orders created vs stock.' },
  { id: 'R10', title: '"Unique customers per day" is slow',
    idea: 'Broken: COUNT(DISTINCT) over 1M orders. Fixed: one HyperLogLog per day (12 KB each, ~1% error).',
    watch: 'Query time, memory and the error.' },
];

export interface SearchProblem {
  id: 'E01' | 'E02' | 'E04'; title: string; idea: string; presets: string[]; placeholder: string; facets: boolean;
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
];
