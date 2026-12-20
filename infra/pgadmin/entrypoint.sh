#!/bin/sh
# Registers the PracticeProd Postgres server in pgAdmin at start-up, using values from .env,
# so nothing is hard-coded. Then hands over to the image's normal entrypoint.
set -eu

# pgAdmin resolves "PassFile" relative to the login user's storage dir:
#   /var/lib/pgadmin/storage/<email with @ replaced by _>/
STORAGE_DIR="/var/lib/pgadmin/storage/$(echo "${PGADMIN_DEFAULT_EMAIL}" | sed 's/@/_/')"
mkdir -p "${STORAGE_DIR}"

# host:port:db:user:password  (must be 0600 or libpq ignores it)
echo "postgres:5432:*:${POSTGRES_USER}:${POSTGRES_PASSWORD}" > "${STORAGE_DIR}/pgpass"
chmod 600 "${STORAGE_DIR}/pgpass"

cat > /tmp/servers.json <<JSON
{
  "Servers": {
    "1": {
      "Name": "PracticeProd (${POSTGRES_DB})",
      "Group": "PracticeProd",
      "Host": "postgres",
      "Port": 5432,
      "MaintenanceDB": "${POSTGRES_DB}",
      "Username": "${POSTGRES_USER}",
      "PassFile": "/pgpass",
      "SSLMode": "prefer"
    }
  }
}
JSON

export PGADMIN_SERVER_JSON_FILE=/tmp/servers.json
# re-import on every start so .env changes are picked up
export PGADMIN_REPLACE_SERVERS_ON_STARTUP=True
exec /entrypoint.sh
