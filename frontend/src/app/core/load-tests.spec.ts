import { LoadTestRun, PromSeries, compareRuns, defaultPair, formatSeconds, parseRuns } from './load-tests';

const s = (name: string, testid: string, values: [number, number][], labels: Record<string, string> = {}): PromSeries =>
  ({ metric: { __name__: name, testid, ...labels }, values: values.map(([t, v]): [number, string] => [t, String(v)]) });
const ok = { name: '/a', status: '200', expected_response: 'true' };
const bad = { name: '/a', status: '500', expected_response: 'false' };
const parse = (result: PromSeries[]) => parseRuns({ data: { result } });
const run = (id: string, p95 = 1) => ({ id, results: [{ name: '/a', p95 }] }) as unknown as LoadTestRun;

describe('load test runs', () => {
  it('uses the last sample, and counts failures over all status codes', () => {
    const [r] = parse([
      s('k6_vus', 'x', [[100, 5], [110, 4]]),
      s('k6_http_reqs_total', 'x', [[100, 40], [110, 99]], ok), s('k6_http_reqs_total', 'x', [[110, 1]], bad),
      s('k6_http_req_duration_p95', 'x', [[100, 9], [110, 0.5]], ok), s('k6_http_req_duration_p95', 'x', [[110, 7]], bad),
    ]);
    expect([r.users, r.requests, r.perSecond, r.failedShare, r.slowestP95]).toEqual([5, 100, 10, 0.01, 0.5]);
  });

  it('keeps only the latest run of a re-used TEST_ID, without old failures', () => {
    const [r, ...rest] = parse([
      s('k6_vus', 'x', [[100, 50], [1000, 5]]),
      s('k6_http_reqs_total', 'x', [[100, 900], [1000, 10]], ok), s('k6_http_reqs_total', 'x', [[100, 30]], bad),
      s('k6_http_req_duration_p95', 'x', [[100, 9], [1000, 2]], ok),
    ]);
    expect(rest.length).toBe(0);
    expect([r.users, r.requests, r.failedShare, r.slowestP95]).toEqual([5, 10, 0, 2]);
    expect(r.perSecond).toBeNull();   // only one sample: too short
  });

  it('separates runs started right after each other by the counter reset', () => {
    const [r] = parse([
      s('k6_vus', 'x', [[100, 50], [105, 50], [110.5, 50], [116, 5], [126, 5]]),
      s('k6_http_reqs_total', 'x', [[100, 400], [105, 800], [110, 900], [116.2, 50], [126, 100]], ok),
      s('k6_http_reqs_total', 'x', [[110, 30]], bad),
    ]);
    expect([r.users, r.requests, r.perSecond, r.failedShare]).toEqual([5, 100, 10, 0]);
  });

  it('sorts newest first and returns nothing for an empty Prometheus', () => {
    const at = (id: string, t: number) => s('k6_http_reqs_total', id, [[t, 1]], ok);
    expect(parse([at('old', 1), at('new', 9)]).map(r => r.id)).toEqual(['new', 'old']);
    expect(parse([])).toEqual([]);
  });

  it('pairs x-after with x-before, else the two newest', () => {
    expect(defaultPair([run('smoke'), run('p1-after'), run('p1-before')])).toEqual({ before: 'p1-before', after: 'p1-after' });
    expect(defaultPair([run('b'), run('a')])).toEqual({ before: 'a', after: 'b' });
    expect(defaultPair([run('a')])).toEqual({ before: null, after: 'a' });
  });

  it('compares p95 and treats small differences as noise', () => {
    const verdict = (b: number, a: number) => compareRuns(run('b', b), run('a', a))[0].verdict;
    expect([verdict(1, 0.2), verdict(1, 2), verdict(1, 1.05)]).toEqual(['faster', 'slower', 'similar']);
    expect(compareRuns(null, run('a'))[0].change).toBeNull();
  });

  it('formats durations', () => {
    expect([0.0044, 0.0156, 2.336].map(formatSeconds)).toEqual(['4.4 ms', '16 ms', '2.34 s']);
  });
});
