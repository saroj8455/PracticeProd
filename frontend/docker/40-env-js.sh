#!/bin/sh
# Runs from the Nginx image entrypoint before Nginx starts.
# Writes the Angular runtime config from env vars (root .env -> docker-compose -> here).
set -eu
cat > /usr/share/nginx/html/assets/env.js <<JS
window.__env = {
  appName: '${APP_NAME}',
  apiBaseUrl: '${API_BASE_URL}',
  timezone: '${TZ}',
  grafanaPort: ${GRAFANA_PORT:-0},
  prometheusPort: ${PROMETHEUS_PORT:-0},
  kafkaUiPort: ${KAFKA_UI_PORT:-0},
  pgadminPort: ${PGADMIN_PORT:-0}
};
JS
echo "40-env-js.sh: wrote assets/env.js (apiBaseUrl=${API_BASE_URL}, timezone=${TZ})"
