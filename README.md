# Bank ledger

A double-entry bank ledger service, designed to stay correct under simultaneous requests,
retries and crashes. Built with Java 21, Spring Boot and PostgreSQL.

This is a learning project. A real company should usually adopt an existing ledger.

**Status:** in progress. The service starts and connects to its database. Accounts and
transfers are not built yet.

## Run it

You need Java 21 and Docker. Run these from the project folder.

1. Copy the settings file, then replace the three passwords in `.env`:

   ```
   cp .env.example .env
   ```

2. Start the database:

   ```
   docker compose up -d --wait
   ```

3. Start the service. On Windows use `.\mvnw.cmd` instead of `./mvnw`:

   ```
   ./mvnw spring-boot:run
   ```

4. Open http://localhost:8080/actuator/health. It should show `"status":"UP"`.

Set the passwords before the first start. PostgreSQL reads them only when it creates its
storage, so changing `.env` later does not change them.

## Test it

```
./mvnw verify
```

The tests start their own temporary PostgreSQL in Docker and do not use your local database.

## Design decisions

See [docs/DECISIONS.md](docs/DECISIONS.md).
