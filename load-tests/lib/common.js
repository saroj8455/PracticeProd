// Shared by every load test (smoke.js, pNNN.js). Runs in the compose service `k6`; settings come from the root .env.
import http from 'k6/http';
import { check } from 'k6';

export const BASE_URL = __ENV.BASE_URL;

/**
 * Standard options. `testId` labels the run in Grafana, so "before" and "after" can be compared.
 * Override per run without editing the script:
 *   docker compose run --rm -e TEST_ID=p061-before -e K6_VUS=20 -e K6_DURATION=1m k6 run p061.js
 */
export function options(testId, extra = {}) {
  return {
    vus: 5,
    duration: '30s',
    summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
    tags: { testid: __ENV.TEST_ID || testId },
    thresholds: { http_req_failed: ['rate<0.01'], checks: ['rate>0.99'] },
    ...extra,
  };
}

/** GET + status check. `name` groups URLs that contain ids (/api/orders/1, /2 ... -> one line in Grafana). */
export function get(path, name = path) {
  const res = http.get(`${BASE_URL}${path}`, { tags: { name } });
  check(res, { 'status is 200': r => r.status === 200 });
  return res;
}
