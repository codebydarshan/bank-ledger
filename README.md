# Bank ledger

A double-entry bank ledger service, designed to stay correct under simultaneous requests,
retries and crashes. Built with Java 21, Spring Boot and PostgreSQL.

This is a learning project. A real company should usually adopt an existing ledger.

**Status:** in progress. You can open accounts and read them. Moving money and real login
are not built yet.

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

3. Start the service in local mode. On Windows use `.\mvnw.cmd` instead of `./mvnw`:

   ```
   ./mvnw spring-boot:run "-Dspring-boot.run.profiles=local"
   ```

   Local mode replaces login with one test user and accepts connections only from your own
   computer. Without it, account requests are refused with 401.

4. Open http://localhost:8080/actuator/health. It should show `"status":"UP"`.

5. Open an account:

   ```
   curl -H "Content-Type: application/json" -d '{"type":"CHEQUING"}' http://localhost:8080/api/v1/accounts
   ```

   In Windows PowerShell:

   ```
   Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/v1/accounts -ContentType 'application/json' -Body '{"type":"CHEQUING"}'
   ```

Set the passwords before the first start. PostgreSQL reads them only when it creates its
storage, so changing `.env` later does not change them.

## Test it

```
./mvnw verify
```

The tests start their own temporary PostgreSQL in Docker and do not use your local database.

## Design decisions

See [docs/DECISIONS.md](docs/DECISIONS.md).
