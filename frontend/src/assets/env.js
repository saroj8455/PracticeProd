// Runtime config. In Docker this file is REWRITTEN at container start from the root .env
// (frontend/docker/40-env-js.sh), so one image works for every environment.
// These values are only used by `ng serve` (local dev with proxy.conf.json).
window.__env = {
  appName: 'practiceprod-api',
  apiBaseUrl: '/api',
  timezone: 'Asia/Kolkata',
  grafanaPort: 3000,
  prometheusPort: 9090,
  kafkaUiPort: 8090,
  pgadminPort: 5050
};
