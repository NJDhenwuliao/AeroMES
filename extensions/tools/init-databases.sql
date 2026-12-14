\set ON_ERROR_STOP on
\getenv ext_password EXT_DB_PASSWORD
\getenv supply_password SUPPLY_DB_PASSWORD

SELECT format('CREATE ROLE aeromes_ext LOGIN PASSWORD %L', :'ext_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'aeromes_ext') \gexec
SELECT format('CREATE ROLE aeromes_supply LOGIN PASSWORD %L', :'supply_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'aeromes_supply') \gexec

SELECT 'CREATE DATABASE aeromes_extension_db OWNER aeromes_ext'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'aeromes_extension_db') \gexec
SELECT 'CREATE DATABASE aeromes_supply_db OWNER aeromes_supply'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'aeromes_supply_db') \gexec

REVOKE CONNECT ON DATABASE aeromes_extension_db FROM PUBLIC;
REVOKE CONNECT ON DATABASE aeromes_supply_db FROM PUBLIC;

\connect aeromes_extension_db
CREATE EXTENSION IF NOT EXISTS vector;
