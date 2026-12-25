-- ledger_app may use the schema but not create anything in it.
-- Rights on each table are granted by the migration that creates the table.
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO ledger_app;
