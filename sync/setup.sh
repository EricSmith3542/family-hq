#!/bin/sh
# Gives the sync service its own database login and storage. Runs each time the app
# starts, and is safe to repeat.
set -eu

psql -v ON_ERROR_STOP=1 -v password="$PGPASSWORD" --quiet <<'SQL'
-- "GRANT ... ON" below is what this login can query. REPLICATION also lets it follow
-- every change in the database, so treat it as able to read everything. It cannot
-- change the app's data.
SELECT 'CREATE ROLE powersync' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'powersync') \gexec
ALTER ROLE powersync WITH LOGIN REPLICATION BYPASSRLS PASSWORD :'password';

GRANT USAGE ON SCHEMA public TO powersync;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM powersync;
-- Never add password, google_connection, email_scan or scanned_email. Devices do not
-- need them, and the first two hold secrets.
GRANT SELECT ON list_item, notice, household_member, device, subscription TO powersync;

-- Only these tables are sent to the sync service.
SELECT 'CREATE PUBLICATION powersync' WHERE NOT EXISTS (SELECT FROM pg_publication WHERE pubname = 'powersync') \gexec
ALTER PUBLICATION powersync SET TABLE list_item, notice, household_member, device, subscription;

-- The service's own working data. It can always be rebuilt from the app's data.
SELECT 'CREATE DATABASE powersync_storage OWNER powersync' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'powersync_storage') \gexec
SQL
