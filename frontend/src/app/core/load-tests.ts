/**
 * Turns raw k6 samples (k6 -> Prometheus remote write) into test runs. Pure functions, no Angular.
 * k6 sends running totals, so the last sample of a series is the result of the whole run.
 */

/** Prometheus instant query on a range selector: every stored sample as [unix seconds, value]. */
export interface PromResponse { data: { result: PromSeries[] }; }
export interface PromSeries { metric: Record<string, string>; values: [number, string][]; }

export interface RequestResult {
  name: string;          // "/api/orders/{id}"
  requests: number;
  failed: number;
  /** seconds */
  p50: number; p95: number; p99: number; max: number;
}

export interface LoadTestRun {
  id: string;            // TEST_ID
  start: Date;
  end: Date;
  users: number;
  requests: number;
  perSecond: number | null;   // null = run too short to tell
  failedShare: number;   // 0..1
  slowestP95: number;    // seconds, of the slowest request
  results: RequestResult[];
}

export const LOAD_TEST_QUERY = '{__name__=~"k6_vus|k6_http_reqs_total|k6_http_req_duration_(p50|p95|p99|max)"}[15d]';

/** k6 sends at least every 5 s, so a longer silence means a new run with the same TEST_ID. */
const RUN_GAP_SECONDS = 15;

/** Newest run first. A re-used TEST_ID gives one entry: its latest run. */
export function parseRuns(response: PromResponse): LoadTestRun[] {
  const byId = new Map<string, PromSeries[]>();
  for (const s of response.data.result) {
    const id = s.metric['testid'];
    if (id && s.values.length) byId.set(id, [...(byId.get(id) ?? []), s]);
  }
  return [...byId].map(([id, series]) => toRun(id, series))
    .filter((r): r is LoadTestRun => r !== null)
    .sort((a, b) => b.end.getTime() - a.end.getTime());
}

function toRun(id: string, all: PromSeries[]): LoadTestRun | null {
  const start = latestRunStart(all);
  const series = all
    .map(s => ({ ...s, values: s.values.filter(([t]) => t >= start) }))
    .filter(s => s.values.length);
  const named = (n: string) => series.filter(s => s.metric['__name__'] === n);
  const last = (s: PromSeries) => Number(s.values[s.values.length - 1][1]);

  const counts = named('k6_http_reqs_total');
  const results = [...new Set(counts.map(s => s.metric['name']))].sort().map((name): RequestResult => {
    // one series per status code; percentiles can't be merged, so use the status most requests got
    const mine = counts.filter(s => s.metric['name'] === name).sort((a, b) => last(b) - last(a));
    const stat = (m: string) => {
      const s = named(`k6_http_req_duration_${m}`)
        .find(x => x.metric['name'] === name && x.metric['status'] === mine[0].metric['status']);
      return s ? last(s) : 0;
    };
    return {
      name, requests: sum(mine.map(last)),
      failed: sum(mine.filter(s => s.metric['expected_response'] === 'false').map(last)),
      p50: stat('p50'), p95: stat('p95'), p99: stat('p99'), max: stat('max'),
    };
  });
  if (!results.length) return null;

  const end = Math.max(...series.map(s => s.values[s.values.length - 1][0]));
  const requests = sum(results.map(r => r.requests));
  return {
    id, start: new Date(start * 1000), end: new Date(end * 1000), requests, results,
    users: Math.max(0, ...named('k6_vus').flatMap(s => s.values.map(([, v]) => Number(v)))),
    // samples arrive every ~5 s: close to k6's own figure for a normal run, meaningless for a very short one
    perSecond: end - start >= 10 ? requests / (end - start) : null,
    failedShare: requests ? sum(results.map(r => r.failed)) / requests : 0,
    slowestP95: Math.max(...results.map(r => r.p95)),
  };
}

/**
 * Where the latest run of this TEST_ID starts: after its last long silence, or, for runs started right after
 * each other, at the pause where a request counter fell back (every run counts from zero).
 */
function latestRunStart(series: PromSeries[]): number {
  const times = [...new Set(series.flatMap(s => s.values.map(([t]) => t)))].sort((a, b) => a - b);
  let start = times[0];
  for (let i = 1; i < times.length; i++) if (times[i] - times[i - 1] > RUN_GAP_SECONDS) start = times[i];

  let reset: [from: number, to: number] | null = null;
  for (const { metric, values } of series) {
    if (metric['__name__'] !== 'k6_http_reqs_total') continue;
    for (let i = 1; i < values.length; i++) {
      const dropped = Number(values[i][1]) < Number(values[i - 1][1]);
      if (dropped && (!reset || values[i][0] > reset[1])) reset = [values[i - 1][0], values[i][0]];
    }
  }
  if (!reset || reset[1] <= start) return start;
  // other series have samples in between too; the pause between the runs is the longest silence there
  const [from, to] = reset;
  const between = times.filter(t => t >= from && t <= to);
  let longest = 0;
  for (let i = 1; i < between.length; i++) {
    const gap = between[i] - between[i - 1];
    if (gap > longest) { longest = gap; start = between[i]; }
  }
  return start;
}

const sum = (n: number[]) => n.reduce((a, b) => a + b, 0);

/** Default comparison: the newest "x-after" with its "x-before", otherwise the two newest runs. */
export function defaultPair(runs: LoadTestRun[]): { before: string | null; after: string | null } {
  for (const r of runs) {
    const before = r.id.replace(/-after$/, '-before');
    if (before !== r.id && runs.some(x => x.id === before)) return { before, after: r.id };
  }
  return { before: runs[1]?.id ?? null, after: runs[0]?.id ?? null };
}

export interface Comparison {
  name: string;
  before: RequestResult | null;
  after: RequestResult | null;
  /** p95 change: -0.8 = 80% lower. null when one side is missing */
  change: number | null;
  verdict: 'faster' | 'slower' | 'similar' | null;
}

/** Below 10% is called "similar": a laptop varies that much between identical runs. */
export function compareRuns(before: LoadTestRun | null, after: LoadTestRun | null): Comparison[] {
  const names = new Set([...(before?.results ?? []), ...(after?.results ?? [])].map(r => r.name));
  return [...names].sort().map(name => {
    const b = before?.results.find(r => r.name === name) ?? null;
    const a = after?.results.find(r => r.name === name) ?? null;
    const change = b && a && b.p95 > 0 ? (a.p95 - b.p95) / b.p95 : null;
    const verdict = change === null ? null : change <= -0.1 ? 'faster' : change >= 0.1 ? 'slower' : 'similar';
    return { name, before: b, after: a, change, verdict };
  });
}

/** 0.0156 -> "16 ms", 2.336 -> "2.34 s" */
export function formatSeconds(s: number): string {
  return s >= 1 ? `${s.toFixed(2)} s` : s >= 0.01 ? `${Math.round(s * 1000)} ms` : `${(s * 1000).toFixed(1)} ms`;
}
