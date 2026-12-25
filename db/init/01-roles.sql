-- PostgreSQL runs this once, as the admin user, when the data volume is first created.

\getenv owner_password LEDGER_OWNER_PASSWORD
\getenv app_password LEDGER_APP_PASSWORD

-- ledger_owner changes the structure. ledger_app runs the service.
CREATE ROLE ledger_owner LOGIN PASSWORD :'owner_password';
CREATE ROLE ledger_app LOGIN PASSWORD :'app_password';

-- Only these two users may connect.
REVOKE ALL ON DATABASE bankledger FROM PUBLIC;
GRANT CONNECT ON DATABASE bankledger TO ledger_owner, ledger_app;

ALTER SCHEMA public OWNER TO ledger_owner;
