# Bank ledger

A double-entry bank ledger service, designed to stay correct under simultaneous requests,
retries and crashes. Built with Java 21, Spring Boot and PostgreSQL.

This is a learning project. A real company should usually adopt an existing ledger.

**Status:** in progress. You can open and read accounts, deposit, withdraw, transfer, view an
account's history and check that the whole ledger adds up. Simultaneous and
repeated requests are safe. Real login is not built yet.

## Run it

You need Java 21 and Docker. Run these from the project folder.

1. Copy the settings file, then replace the five passwords in `.env`:

   ```
   cp .env.example .env
   ```

2. Start the database and Keycloak, the login system. The first start downloads both:

   ```
   docker compose up -d --wait
   ```

3. Start the service in local mode. On Windows use `.\mvnw.cmd` instead of `./mvnw`:

   ```
   ./mvnw spring-boot:run "-Dspring-boot.run.profiles=local"
   ```

   Local mode replaces login with a test customer, or a test teller or admin when a request has
   the header `X-Test-User: teller` or `X-Test-User: admin`. It accepts connections only from your own computer. Without
   local mode, these requests are refused with 401.

4. Open http://localhost:8080/actuator/health. It should show `"status":"UP"`.

5. Open an account:

   ```
   curl -H "Content-Type: application/json" -d '{"type":"CHEQUING"}' http://localhost:8080/api/v1/accounts
   ```

   In Windows PowerShell:

   ```
   Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/v1/accounts -ContentType 'application/json' -Body '{"type":"CHEQUING"}'
   ```

6. Deposit $50.00 as a teller, using the account number from step 5. Amounts are in cents.
   Every payment needs an `Idempotency-Key`: 16 to 64 letters, digits or hyphens. Use a new one
   for each payment. If you repeat a request with the same key, you get the first reply again and
   no more money moves:

   ```
   curl -H "X-Test-User: teller" -H "Idempotency-Key: my-first-deposit-1" -H "Content-Type: application/json" -d '{"accountNumber":"PASTE_NUMBER","amountCents":5000}' http://localhost:8080/api/v1/deposits
   ```

   In Windows PowerShell:

   ```
   Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/v1/deposits -Headers @{'X-Test-User'='teller'; 'Idempotency-Key'=(New-Guid).Guid} -ContentType 'application/json' -Body '{"accountNumber":"PASTE_NUMBER","amountCents":5000}'
   ```

   Use `/withdrawals` in the same way to take money out.

7. Open a second account as in step 5, then send it $20.00. Use the `id` of the first account
   and the `accountNumber` of the second:

   ```
   curl -H "Idempotency-Key: my-first-transfer-1" -H "Content-Type: application/json" -d '{"sourceAccountId":"PASTE_ID","destinationAccountNumber":"PASTE_NUMBER","amountCents":2000}' http://localhost:8080/api/v1/transfers
   ```

   In Windows PowerShell:

   ```
   Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/v1/transfers -Headers @{'Idempotency-Key'=(New-Guid).Guid} -ContentType 'application/json' -Body '{"sourceAccountId":"PASTE_ID","destinationAccountNumber":"PASTE_NUMBER","amountCents":2000}'
   ```

   The reply contains the transfer's `id`. View it again at `/api/v1/transfers/ID`.

8. See an account's history, newest first, at `/api/v1/accounts/ID/entries`. Add `?limit=50` to
   change the number of lines (1 to 100, default 20). For older lines, add `before=` with the
   `id` of the last line you received.

9. As an admin, check that the whole ledger adds up. `balanced` should be `true`:

   ```
   curl -H "X-Test-User: admin" http://localhost:8080/api/v1/admin/reconciliation
   ```

   In Windows PowerShell:

   ```
   Invoke-RestMethod http://localhost:8080/api/v1/admin/reconciliation -Headers @{'X-Test-User'='admin'}
   ```

10. Try the login system. The service does not use it yet. The test users are `alice` and `bob`
    (customers), `tina` (teller) and `adam` (admin). They share the password
    `KEYCLOAK_TEST_USER_PASSWORD` from `.env`. This returns a token that is valid for 5 minutes:

    ```
    curl -d grant_type=password -d client_id=bankledger-practice -d username=alice --data-urlencode "password=PASTE_PASSWORD" http://localhost:8081/realms/bankledger/protocol/openid-connect/token
    ```

    Keycloak's own admin page is http://localhost:8081, with the user `keycloak-admin`.

11. See who did what. The audit log has no web address yet, so read it from the database:

    ```
    docker compose exec postgres psql -U ledger_app -d bankledger -c "SELECT created_at, actor_subject, action, outcome, reason_code FROM audit_log ORDER BY id DESC LIMIT 10"
    ```

Set the passwords before the first start. PostgreSQL reads them only when it creates its
storage, so changing `.env` later does not change them. The same is true for Keycloak.

## Test it

```
./mvnw verify
```

The tests start their own temporary PostgreSQL in Docker and do not use your local database.

## Known limits

- Local mode uses test users. Real login and rate limits are not built yet.
- History cannot be changed by the service, but this is not tamper-proof: a database owner can
  still remove the triggers.
- Payments on one account run one at a time.
- A caller must keep its `Idempotency-Key` until it gets a reply. A retry with a new key counts as
  a new payment.
- Attempts to use another person's account are refused, but not recorded.
- Reconciliation runs only when an admin asks for it, and does not say which account is wrong.
- There are no automatic backups yet.

## Design decisions

See [docs/DECISIONS.md](docs/DECISIONS.md).
