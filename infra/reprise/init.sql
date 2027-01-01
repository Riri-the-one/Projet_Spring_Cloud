-- Un rôle et une base par domaine : aucun service ne lit la base d'un autre.
\set ON_ERROR_STOP on
DO $$
DECLARE d text;
BEGIN
  FOREACH d IN ARRAY ARRAY['customer','event','booking','payment','ticket','notification'] LOOP
    EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', 'ticketflow_' || d, pg_read_file('/demo/' || d || '.secret'));
  END LOOP;
END $$;
SELECT format('CREATE DATABASE %I OWNER %I', rolname, rolname) FROM pg_roles WHERE left(rolname,11)='ticketflow_' \gexec
SELECT format('REVOKE ALL ON DATABASE %I FROM PUBLIC', datname) FROM pg_database WHERE left(datname,11)='ticketflow_' \gexec
