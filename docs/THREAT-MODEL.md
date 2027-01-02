# Threat model

What could be attacked, what stops it, and what risk is left. Checked against the code on 1 January 2027.
It describes the service on a developer's computer. It is not on the internet yet.

## What we protect

1. **Money:** it must not appear, disappear or move without permission.
2. **History:** it must stay complete and unchanged.
3. **Private data:** balances, payments and who owns which account.
4. **Secrets:** passwords, login tokens and signing keys.

## Where trust changes

```text
caller --(1)--> ledger service --(2)--> PostgreSQL
   |                  |
   +----(3)--> Keycloak (public keys)
```

1. Nothing a caller sends is trusted until the token, role, limit and input are checked.
2. The service uses a database user with few rights, so a mistake in the code has limits.
3. Only Keycloak sees passwords. The service trusts tokens that Keycloak signed.

## Threats

| Who | What they try | What stops it | Proof | Risk left |
| --- | --- | --- | --- | --- |
| Stranger | Use a forged, changed or expired token | Signature, issuer, audience and end time are checked | `SecurityTest` | None known |
| Thief | Use a stolen token | Tokens last 5 minutes | `SecurityTest` refuses expired ones | It works until it expires, even after a logout |
| Stranger | Guess passwords | Keycloak slows down repeated wrong logins | None; a Keycloak setting | No second login step |
| Stranger | Put harmful code into the website to steal a login | The browser runs only our own files; text is never treated as HTML; tokens are not stored | `SiteTest`, and a try in a real browser | A harmful browser extension |
| Customer | Read or use another person's account | Owner check in one place; 404; attempts are recorded | `AccessTest` | Nobody is alerted |
| Customer | Create money with a deposit | Only tellers deposit, never to their own account | `CashTest`, `SecurityTest` | See "Teller" |
| Customer | Spend the same money twice | Row locks; a balance cannot go below 0 | `ConcurrencyTest` | None known |
| Customer | Find valid account numbers | 30 tries a minute; one error for missing and frozen | `RateLimitTest`, `TransferTest` | Slow guessing works |
| Anyone | Send harmful input (SQL, extra fields) | Values are never pasted into SQL; unknown fields are refused | `JsonRulesTest`, CodeQL | None known |
| Anyone | Flood the service | A limit for each user; short waits, then `BUSY` | `RateLimitTest`, `AllConnectionsBusyTest` | Requests without a login are not limited |
| Teller | Deposit money that does not exist | Every deposit names the teller in the audit log | `AuditTest` | **Nobody approves large deposits** |
| Admin | Look at accounts out of curiosity | Admins cannot move money | `AccessTest` | **Looking is not recorded** |
| Attacker inside the service | Change history | No right to change or delete it; triggers | `LedgerTablesTest` | **They could add new, balanced entries.** Reconciliation would not notice |
| Database owner | Change anything | Triggers stop accidents, but the owner can remove them | `LedgerTablesTest` | Needs separate, protected copies |
| Supply chain | Hide harmful code in a library or tool | Trivy each week; scan tools fixed to a fingerprint | GitHub builds | Problems that nobody knows yet |
| Anyone | Find a password in the code | `.env` stays out of Git; gitleaks reads every commit | GitHub builds | Simple passwords are not recognised |

**An honest mistake is a risk too:** a caller that forgets its `Idempotency-Key` and sends a payment again
makes a second payment. The server cannot tell the difference.

## Must be done before going live

- [ ] HTTPS, so that nobody can read tokens on the way
- [ ] Keycloak in production mode, without the test users and the client `bankledger-practice`
- [ ] New passwords, made only for the server
- [ ] No public access to PostgreSQL or to Keycloak's admin page
- [ ] Backups, and a test that restores one
- [ ] Decide whether requests without a login need a limit
- [ ] Decide whether Swagger UI stays public

## Not covered

Identity checks, fraud detection, legal rules for banks, and attacks on the server or the cloud provider.
