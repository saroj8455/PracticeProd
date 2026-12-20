#!/bin/sh
# Runs from the Nginx image entrypoint before Nginx starts.
# Writes the Angular runtime config from env vars (root .env -> docker-compose -> here).
set -eu
cat > /usr/share/nginx/html/assets/env.js <<JS
window.__env = {
  appName: '${APP_NAME}',
  apiBaseUrl: '${API_BASE_URL}',
  timezone: '${TZ}'
};
JS
echo "40-env-js.sh: wrote assets/env.js (apiBaseUrl=${API_BASE_URL}, timezone=${TZ})"
