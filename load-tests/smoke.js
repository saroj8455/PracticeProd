// Smoke test of the base API: proves that the app, k6, Prometheus and Grafana work together.
// Run:  docker compose run --rm k6 run smoke.js
import { sleep } from 'k6';
import exec from 'k6/execution';
import { get, options as base } from './lib/common.js';

export const options = base('smoke');

export default function () {
  // page from the iteration number, not random: every run asks for the same data
  const page = exec.scenario.iterationInTest % 50;

  get('/api/ping');
  get('/api/dashboard/stats');
  const list = get(`/api/orders?page=${page}&size=20&sort=id&direction=desc`, '/api/orders');
  const first = list.status === 200 ? list.json('content.0.id') : null;
  if (first) get(`/api/orders/${first}`, '/api/orders/{id}');
  sleep(0.5);
}
