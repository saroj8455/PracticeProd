import { APP_ENV } from './env';

export interface ToolLink { label: string; description: string; icon: string; url: string; }

/** Local tools from the stack, on the same host the app is opened from (ports from the root .env). */
export function toolLinks(): ToolLink[] {
  const host = `${location.protocol}//${location.hostname}`;
  const all: (ToolLink & { port: number })[] = [
    { label: 'Grafana', description: 'Dashboards: latency, JVM, pools', icon: 'insights', port: APP_ENV.grafanaPort, url: '' },
    { label: 'Prometheus', description: 'Raw metrics & targets', icon: 'query_stats', port: APP_ENV.prometheusPort, url: '' },
    { label: 'Kafka UI', description: 'Topics, partitions, consumer lag', icon: 'hub', port: APP_ENV.kafkaUiPort, url: '' },
    { label: 'pgAdmin', description: 'Browse & query Postgres', icon: 'storage', port: APP_ENV.pgadminPort, url: '' },
  ];
  return all.filter(t => t.port > 0).map(({ port, ...t }) => ({ ...t, url: `${host}:${port}` }));
}
