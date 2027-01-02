# Bank ledger

A double-entry bank ledger service, designed to stay correct under simultaneous requests,
retries and crashes. Built with Java 21, Spring Boot and PostgreSQL.

This is a learning project. A real company should usually adopt an existing ledger.

**Status:** in progress. You can open and read accounts, deposit, withdraw, transfer, view an
account's history and check that the whole ledger adds up. Simultaneous and
repeated requests are safe, every request needs a login, and each user has a rate limit.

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

3. Start the service. On Windows use `.\mvnw.cmd` instead of `./mvnw`:

   ```
   ./mvnw spring-boot:run
   ```

   It accepts connections only from your own computer.

4. Open http://localhost:8080/actuator/health. It should show `"status":"UP"`.

## Try it

Every request needs a login token. The test users are `alice` and `bob` (customers), `tina`
(teller) and `adam` (admin). They share the password `KEYCLOAK_TEST_USER_PASSWORD` from `.env`.
Tokens last 5 minutes, so these examples fetch a new one for each request.

### The website

Open http://localhost:8080 and log in as `alice`. Use `localhost`, not `127.0.0.1`. You can see your
accounts and open new ones. History and sending money are being built.

### All endpoints, with Swagger UI

1. Open http://localhost:8080/swagger-ui.html. Use `localhost`, not `127.0.0.1`.
2. Click **Authorize**, leave `client_secret` empty, click **Authorize** again and log in.
3. Open an endpoint, click **Try it out**, fill it in and click **Execute**.

A payment needs a new `Idempotency-Key`, such as the output of `New-Guid` or `uuidgen`. To switch
users, log out at http://localhost:8081/realms/bankledger/protocol/openid-connect/logout, then
authorize again.

If you started Keycloak with an older version of this project, it may say "Client not found". This adds what
is missing and changes nothing else:

```
docker compose exec keycloak bash -c '/opt/keycloak/bin/kcadm.sh create partialImport -r bankledger -s ifResourceExists=SKIP -o -f /opt/keycloak/data/import/bankledger-realm.json --no-config --server http://localhost:8080 --realm master --user keycloak-admin --password $KC_BOOTSTRAP_ADMIN_PASSWORD'
```

### In a terminal

In Windows PowerShell, from the project folder, paste this once in each new window:

```powershell
$url = 'http://localhost:8080/api/v1'
function Get-Login($user) {
    $password = (Select-String '^KEYCLOAK_TEST_USER_PASSWORD=(.*)' .env).Matches.Groups[1].Value
    $login = @{ grant_type = 'password'; client_id = 'bankledger-practice'; username = $user; password = $password }
    $reply = Invoke-RestMethod -Method Post -Uri http://localhost:8081/realms/bankledger/protocol/openid-connect/token -Body $login
    @{ Authorization = "Bearer $($reply.access_token)"; 'Idempotency-Key' = (New-Guid).Guid }
}
```

Then open two accounts, deposit $100.00 as the teller, send $40.00 from Alice to Bob, and check
the ledger as the admin. Amounts are in cents:

```powershell
$a = Invoke-RestMethod -Method Post -Uri $url/accounts -Headers (Get-Login alice) -ContentType 'application/json' -Body '{"type":"CHEQUING"}'
$b = Invoke-RestMethod -Method Post -Uri $url/accounts -Headers (Get-Login bob) -ContentType 'application/json' -Body '{"type":"CHEQUING"}'
$cash = @{ accountNumber = $a.accountNumber; amountCents = 10000 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri $url/deposits -Headers (Get-Login tina) -ContentType 'application/json' -Body $cash
$send = @{ sourceAccountId = $a.id; destinationAccountNumber = $b.accountNumber; amountCents = 4000 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri $url/transfers -Headers (Get-Login alice) -ContentType 'application/json' -Body $send
Invoke-RestMethod $url/accounts/$($a.id)/entries -Headers (Get-Login alice)
Invoke-RestMethod $url/admin/reconciliation -Headers (Get-Login adam)
```

With curl, fetch a token and send it like this:

```
curl -d grant_type=password -d client_id=bankledger-practice -d username=alice --data-urlencode "password=PASTE_PASSWORD" http://localhost:8081/realms/bankledger/protocol/openid-connect/token
curl -H "Authorization: Bearer PASTE_TOKEN" http://localhost:8080/api/v1/accounts
```

| Request | Role | What it does |
| --- | --- | --- |
| `POST /accounts` | customer | Opens an account: `type` is `CHEQUING` or `SAVINGS` |
| `GET /accounts` | customer | Lists your own accounts |
| `GET /accounts/ID` | customer, admin | Shows an account. Customers see only their own |
| `GET /accounts/ID/entries` | customer, admin | History, newest first. `limit` is 1 to 100. For older lines, send the last `id` as `before` |
| `POST /transfers` | customer | Sends money |
| `GET /transfers/ID` | customer, admin | Shows a transfer to its sender, its receiver or an admin |
| `POST /deposits`, `/withdrawals` | teller | Moves cash |
| `POST /accounts/ID/freeze`, `/unfreeze` | admin | Stops an account from moving money, or allows it again. Needs a `reason` |
| `GET /admin/reconciliation` | admin | Checks that the whole ledger adds up |

All addresses start with `/api/v1`. Every payment needs an `Idempotency-Key`: 16 to 64 letters,
digits or hyphens, new for each payment. If you repeat a request with the same key, you get the
first reply again and no more money moves.

Each user can send 120 reads and 30 other requests a minute. After that, requests get a 429 error,
and its `Retry-After` header says how many seconds to wait. Nothing was changed, so a payment can be
sent again with the same key. The limits are in `application.yaml`.

To see who did what, read the audit log from the database:

```
docker compose exec postgres psql -U ledger_app -d bankledger -c "SELECT created_at, actor_subject, action, outcome, reason_code, note FROM audit_log ORDER BY id DESC LIMIT 10"
```

Keycloak's own admin page is http://localhost:8081, with the user `keycloak-admin`.

Set the passwords before the first start. PostgreSQL reads them only when it creates its
storage, so changing `.env` later does not change them. The same is true for Keycloak.

## Test it

```
./mvnw verify
```

The tests start their own temporary PostgreSQL in Docker and do not use your local database or Keycloak.

On GitHub, every push is also scanned for security mistakes in the code (CodeQL), known weaknesses in
the libraries (Trivy) and passwords saved by accident (gitleaks).

## Known limits

- Keycloak runs in practice mode with test users. This setup must not be put on the internet.
- Swagger UI can be opened without a login. It describes the API, but every request on it needs a token.
- Rate limits count per user, in memory. A restart resets them, and requests without a valid login
  are refused but not limited.
- A token works until it expires, even after logging out or losing a role.
- History cannot be changed by the service, but this is not tamper-proof: a database owner can
  still remove the triggers.
- Payments on one account run one at a time.
- The service uses 10 database connections. If none is free within 3 seconds, a request gets a 503
  `BUSY` error and can be sent again.
- A caller must keep its `Idempotency-Key` until it gets a reply. A retry with a new key counts as
  a new payment.
- Attempts to use another person's account are recorded, but nobody is alerted.
- An admin can see every account, and looking is not recorded.
- Reconciliation runs only when an admin asks for it, and does not say which account is wrong.
- There are no automatic backups yet.

## Design and security

- [docs/DECISIONS.md](docs/DECISIONS.md): every decision, with the reason and the trade-off
- [docs/THREAT-MODEL.md](docs/THREAT-MODEL.md): what could be attacked, and what stops it
