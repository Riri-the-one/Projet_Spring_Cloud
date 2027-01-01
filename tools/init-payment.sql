-- Exécuter avec psql en tant que ticketflow_admin dans le conteneur postgres.
\set ON_ERROR_STOP on
\getenv password PAYMENT_DB_PASSWORD
SELECT length(:'password') > 0 AS valid_password \gset
\if :valid_password
\else
  \warn 'PAYMENT_DB_PASSWORD requis'
  \quit 1
\endif
SELECT format('CREATE ROLE ticketflow_payment LOGIN PASSWORD %L', :'password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'ticketflow_payment') \gexec
\unset password
SELECT 'CREATE DATABASE ticketflow_payment TEMPLATE template0'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'ticketflow_payment') \gexec
REVOKE ALL ON DATABASE ticketflow_payment FROM PUBLIC;
GRANT CONNECT, TEMPORARY ON DATABASE ticketflow_payment TO ticketflow_payment;
\connect ticketflow_payment
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO ticketflow_payment;
