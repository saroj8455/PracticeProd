#!/bin/sh
# Entry point of the `seed` compose service (profile: tools).
#   docker compose run --rm seed
#   docker compose run --rm -e SEED_ORDERS=100000 seed      # smaller run
# Connection settings arrive as PG* env vars from docker-compose.yml (values from .env).
set -eu

echo "Seeding ${PGDATABASE} on ${PGHOST} (TZ=${TZ})"
echo "  customers=${SEED_CUSTOMERS} products=${SEED_PRODUCTS} orders=${SEED_ORDERS} audit_logs=${SEED_AUDIT_LOGS} random=${SEED_RANDOM}"

# The schema is owned by Flyway in the backend: refuse to run before it exists.
if ! psql -tAc "select 1 from flyway_schema_history where success limit 1" 2>/dev/null | grep -q 1; then
  echo "ERROR: base schema not found. Start the backend once so Flyway creates it:"
  echo "       docker compose up -d backend"
  exit 1
fi

start=$(date +%s)
psql -q \
  -v customers="${SEED_CUSTOMERS}" \
  -v products="${SEED_PRODUCTS}" \
  -v orders="${SEED_ORDERS}" \
  -v audit_logs="${SEED_AUDIT_LOGS}" \
  -v random_seed="${SEED_RANDOM}" \
  -f /seed/seed.sql
echo "Seed finished in $(( $(date +%s) - start )) s"
