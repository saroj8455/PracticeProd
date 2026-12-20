// P001: CSV export. One user downloads the file 3 times, one after another.
//   docker compose run --rm -e TEST_ID=p001-before k6 run p001.js      (after the fix: p001-after)
//   50,000 rows by default; the full export is -e ROWS=200000 (about 3 minutes per download while it is broken)
import http from 'k6/http';
import { check } from 'k6';
import { BASE_URL, options as base } from './lib/common.js';

const ROWS = Number(__ENV.ROWS || 50000);

// a fixed number of downloads instead of 30 s: one slow export can take longer than that. duration = upper limit
export const options = base('p001', { vus: 1, iterations: 3, duration: '15m' });

export default function () {
  const res = http.get(`${BASE_URL}/api/problems/p001/export?rows=${ROWS}`,
    { timeout: '5m', tags: { name: '/api/problems/p001/export' } });
  check(res, {
    'status is 200': r => r.status === 200,
    'has all rows': r => r.status === 200 && r.body.split('\n').length === ROWS + 2,   // header + rows + empty end
  });
}
