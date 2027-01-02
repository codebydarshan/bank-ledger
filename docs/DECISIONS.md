# Decisions

Each entry lists the choices, what was chosen, why, and the trade-off. "In my words" marks
a reason I gave myself; other reasons come from the design research.

## Scope and way of working

### 1. Build a ledger instead of using an existing one (24 December)
- **Choices:** build it; TigerBeetle; Formance Ledger; Apache Fineract
- **Chosen:** build it
- **Why:** the goal is to understand locking and balancing, which those tools hide.
- **Trade-off:** a real company should usually adopt an existing ledger.

### 2. Small scope (24 December)
- **Choices:** add interest, fees, more currencies, account closing, a UI; or leave them out
- **Chosen:** CAD only, none of those; reversals are the first extra
- **Why:** the value is proof of correctness, not the number of features.
- **Trade-off:** less to show on screen.

### 3. Time limit (24 December)
- **Choices:** open-ended; 2 weeks at most
- **Chosen:** 2 weeks. If it runs over, postpone deployment and extra scanning.
- **Why:** concurrency and idempotency must never be the part that gets cut.
- **Trade-off:** the release may be smaller.

### 4. Public repository, package `com.bankledger` (24 December)
- **Choices:** private until finished; public from day one
- **Chosen:** public from day one
- **Why:** the history shows how the project was built.
- **Trade-off:** mistakes are visible, and a committed secret is exposed at once.

## Design

### 5. One application with modules (24 December)
- **Choices:** modular monolith; microservices
- **Chosen:** modular monolith
- **Why:** a transfer stays inside one database transaction.
- **Trade-off:** parts cannot be deployed or scaled separately.

### 6. Java 21, Spring Boot 4.2.1, PostgreSQL 18 (24 December)
- **Choices:** Java 25; Spring Boot 3.5; MySQL
- **Chosen:** the versions above, plus the library versions Boot manages
- **Why:** long-term support, the current Boot line, and commit-time checks that MySQL lacks.
- **Trade-off:** most tutorials still describe Boot 3.

### 7. Maven (24 December)
- **Choices:** Maven; Gradle
- **Chosen:** Maven
- **Why:** simple, explicit configuration.
- **Trade-off:** slower than Gradle on large builds.

### 8. Two ways to reach the database (24 December)
- **Choices:** JPA everywhere; plain SQL everywhere; both
- **Chosen:** plain SQL to move money, JPA only to open and read accounts
- **Why:** money needs exact control over statement order and locks.
- **Trade-off:** two styles to learn.

### 9. Ledger lines plus a stored balance (24 December)
- **Choices:** balance only; ledger only; both; event sourcing
- **Chosen:** both, checked by reconciliation
- **Why:** fast reads, and every balance can be proven.
- **Trade-off:** the two values could disagree.

### 10. No stored balance for the settlement account (24 December)
- **Choices:** store it; calculate it from the ledger
- **Chosen:** calculate it
- **Why:** storing it makes every deposit and withdrawal wait on one row.
- **Trade-off:** reading it gets slower as history grows.

### 11. Row locks in a fixed order (24 December)
- **Choices:** row locks; conditional update; version column; SERIALIZABLE; lock in Java
- **Chosen:** row locks in a fixed order, with no version column
- **Why:** easy to explain, clear error reasons, and works with several app copies.
- **Trade-off:** transfers on one account run one at a time.

### 12. The database enforces key rules (24 December)
- **Choices:** check in Java only; also check in the database
- **Chosen:** balanced entries and append-only history are also enforced by the database
- **Why:** a bug or manual insert must not break the ledger.
- **Trade-off:** triggers are harder to see and debug.

### 13. Money as whole cents (24 December)
- **Choices:** floating point; decimal; whole cents
- **Chosen:** whole cents in a 64-bit integer
- **Why:** no rounding errors.
- **Trade-off:** amounts must be converted for display.

### 14. Idempotency keys are kept (24 December)
- **Choices:** expire after 24 hours; keep them
- **Chosen:** keep them, including saved rejections
- **Why:** a very late retry must not pay twice, or suddenly succeed.
- **Trade-off:** the table keeps growing.

### 15. Error format (24 December)
- **Choices:** own format; RFC 7807; RFC 9457
- **Chosen:** RFC 9457
- **Why:** it is the current standard and replaced RFC 7807.
- **Trade-off:** none of note.

### 16. Keycloak for login (24 December)
- **Choices:** Keycloak; hosted provider; own login code
- **Chosen:** Keycloak; switch to hosted if setup takes over a day
- **Why:** passwords never touch this service.
- **Trade-off:** more memory use and setup time.

### 17. Three roles (24 December)
- **Choices:** any logged-in user may do everything; separate roles
- **Chosen:** customer transfers, teller deposits and withdraws, admin freezes
- **Why:** a customer must not be able to create money.
- **Trade-off:** more test users and permission tests.

### 18. Hosting on one VM (24 December)
- **Choices:** one VM with Docker Compose; managed database and containers
- **Chosen:** one VM
- **Why:** one bill, and every part is visible.
- **Trade-off:** backups and updates are our job.

## Build

### 19. Maven wrapper, added first (25 December)
- **Choices:** install Maven; add the wrapper
- **Chosen:** the wrapper, generated with a temporary Maven container
- **In my words:** it is convenient for teammates to build with the same version.
- **Trade-off:** extra files in the repository, and a download on first use.

### 20. Commit email and local files (25 December)
- **Choices:** normal email or GitHub's private address; ignore rules in `.gitignore` or `.git/info/exclude`
- **Chosen:** private address; local notes and tool files listed in `.git/info/exclude`
- **Why:** nothing personal is published.
- **Trade-off:** the exclude list and those files are not backed up or cloned.

### 21. Database passwords in `.env` (25 December)
- **Choices:** `.env` plus `.env.example`; password in `compose.yaml`; Docker secrets
- **Chosen:** `.env` plus `.env.example`
- **In my words:** it keeps private keys confidential, and shows others which keys they
  need to set on their own computer.
- **Trade-off:** each person copies the file once; the password is plain text locally.

### 22. PostgreSQL settings (25 December)
- **Choices:** installed on Windows or in Docker; port open to the network or to this computer
- **Chosen:** `postgres:18` in Docker, `127.0.0.1:5432`, a named volume and a health check
- **Why:** same setup for everyone, no outside access, and data survives a new container.
- **Trade-off:** needs Docker; the `18` tag moves to newer minor versions on a fresh download.

### 23. Who creates the database users (25 December)
- **Choices:** first-start setup script; Flyway migration; by hand
- **Chosen:** setup script
- **In my words:** it is automatic and runs the script.
- **Trade-off:** it runs only on empty storage, so the database must be reset once.

### 24. Plan and journal stay local (25 December)
- **Choices:** publish them; keep them on this computer
- **Chosen:** keep them local; only the decisions log is published
- **In my words:** the journal and plan do not need to be on GitHub.
- **Trade-off:** they are not backed up, and readers cannot see the project's progress.

### 25. Setup script written in SQL (25 December)
- **Choices:** shell script; SQL file
- **Chosen:** SQL file, `db/init/01-roles.sql`
- **Why:** Windows line endings can break a shell script inside the Linux container.
- **Trade-off:** it uses `\getenv`, which works only in PostgreSQL's own `psql` tool.

### 26. Who owns the schema (25 December)
- **Choices:** a separate `ledger` schema; the standard `public` schema owned by `ledger_owner`
- **Chosen:** `public`, owned by `ledger_owner`, with default access for other users removed
- **Why:** simpler SQL, and `ledger_app` still gets only what a migration grants.
- **Trade-off:** each new table needs its own grant, or the service cannot use it.

### 27. The app reads `.env` directly (25 December)
- **Choices:** set environment variables by hand; have Spring read `.env`
- **Chosen:** Spring reads `.env`; real environment variables override it
- **Why:** each password is kept in one place for both Docker and the app.
- **Trade-off:** the app must be started from the project folder to find the file.

### 28. Migrations run when the app starts (25 December)
- **Choices:** run Flyway at startup; run it as a separate step
- **Chosen:** at startup, logged in as `ledger_owner`
- **Why:** the structure always matches the code, with no extra command.
- **Trade-off:** the running app also holds the `ledger_owner` password. The split limits
  bugs and SQL injection, but not an attacker who can read the app's settings.

### 29. Which decisions need a discussion (25 December)
- **Choices:** discuss every decision; discuss only the important ones
- **Chosen:** discuss deleting data, security, new tables or endpoints, and scope changes.
  Small choices follow the recommendation and are logged here.
- **Why:** pieces get finished without stopping, while the risky choices still get attention.
- **Trade-off:** small choices are reviewed after they are made, not before.

### 30. Tests use a real PostgreSQL (25 December)
- **Choices:** H2 in memory; the local database; a temporary PostgreSQL (Testcontainers)
- **Chosen:** a temporary PostgreSQL 18, set up by the same `01-roles.sql`
- **Why:** H2 locks differently, so concurrency tests on it would prove little. A temporary
  database also keeps tests away from local data.
- **Trade-off:** tests need Docker and take longer to start.

### 31. One test database shared by all test classes (25 December)
- **Choices:** a new container for each test class; one shared container
- **Chosen:** one shared container
- **Why:** starting PostgreSQL for every class would make the build slow.
- **Trade-off:** tests must not depend on data left behind by other tests.

### 32. GitHub build (25 December)
- **Choices:** pin actions to a major version or to an exact commit; when to build
- **Chosen:** official actions at major versions, read-only access, on pushes to `main` and
  on pull requests
- **Why:** easy to read, and fixes arrive automatically.
- **Trade-off:** an exact commit is safer if an action is ever compromised. Review in step 7.

### 33. Short README now (25 December)
- **Choices:** write it at the end; write the start commands now
- **Chosen:** start commands now, the full README in step 8
- **Why:** step 1 is finished only when a fresh copy starts from documented commands.
- **Trade-off:** it must be kept up to date.

### 34. The database allows only one SYSTEM account (25 December)
- **Choices:** rely on the code to create only one; have the database enforce it
- **Chosen:** a unique index that allows one SYSTEM row
- **Why:** two settlement accounts would split the bank's side of the ledger.
- **Trade-off:** a second system account, such as one for fees, would need a new migration.

### 35. Settlement account number is `000000000000` (25 December)
- **Choices:** a normal-looking number; all zeros
- **Chosen:** all zeros, with a fixed ID
- **Why:** easy to recognise, and still a valid 12-digit number.
- **Trade-off:** transfers must refuse it as a destination. Must be tested in step 3.

### 36. Table rules are tested one by one (25 December)
- **Choices:** check only that a bad row fails; check which rule refused it
- **Chosen:** check the name of the rule
- **Why:** a row refused for the wrong reason would hide a missing rule.
- **Trade-off:** renaming a rule means updating its test.

### 37. Random account numbers (25 December)
- **Choices:** count upwards; random digits
- **Chosen:** 11 secure random digits plus a Luhn check digit
- **Why:** counting upwards would make other customers' numbers easy to guess.
- **Trade-off:** two numbers could collide, so the service must try again. This is built with
  opening an account.

### 38. Account numbers never start with 0 (25 December)
- **Choices:** allow any first digit; start from 1
- **Chosen:** start from 1
- **Why:** a customer can never get the settlement number, and no leading zero can be lost
  when a number is copied into a spreadsheet.
- **Trade-off:** 10% fewer possible numbers; 90 billion remain.

### 39. Test user until real login (25 December)
- **Choices:** build login first; accept a user name sent by the caller; one fixed test user
- **Chosen:** one fixed test user, only in local mode. Otherwise requests get 401.
- **Why:** accounts can be built now, and a forgotten setting never leaves the service open.
- **Trade-off:** one extra setting at startup. Removed in step 6.

### 40. Local mode listens only on this computer (25 December)
- **Choices:** listen on all networks; only on `127.0.0.1`
- **Chosen:** only on `127.0.0.1`
- **Why:** local mode has no login, so nobody else should reach it.
- **Trade-off:** it cannot be tried from a phone or another computer.

### 41. Handling a taken account number (25 December)
- **Choices:** check first, then save; save and let the database refuse
- **Chosen:** save, and try another number if the `UNIQUE` rule refuses, up to 5 times
- **Why:** two requests can both see a number as free. Only the database can decide safely.
- **Trade-off:** each attempt needs its own transaction.

### 42. Accounts can never be updated through JPA (25 December)
- **Choices:** protect only balance and status; protect the whole account
- **Chosen:** the whole account, using `@Immutable`
- **Why:** one rule covers every column, so an old balance can never be written back.
- **Trade-off:** freezing an account must use plain SQL, which was already the plan.

### 43. Error details (25 December)
- **Choices:** explain exactly what was wrong in the JSON; give a general message
- **Chosen:** a general message for broken JSON, plus a code and a correlation ID
- **Why:** detailed messages can reveal how the program is built.
- **Trade-off:** callers get less help finding their mistake.

### 44. Codes for errors the design does not list (25 December)
- **Choices:** leave Spring's own format; use our format
- **Chosen:** our format, with the standard HTTP name as the code, such as `NOT_FOUND`
- **Why:** callers can handle every error the same way.
- **Trade-off:** a few codes beyond the original design.

### 45. Row values stay out of database error messages (25 December)
- **Choices:** keep PostgreSQL's full messages; hide the values
- **Chosen:** hide them, with `logServerErrorDetail: false`
- **Why:** full account numbers must never reach the log.
- **Trade-off:** some database errors are harder to investigate.

### 46. The owner check is part of the database query (25 December)
- **Choices:** load the account, then check its owner in Java; ask only for the caller's accounts
- **Chosen:** ask only for the caller's accounts
- **Why:** someone else's data is never loaded, and there is no separate check to forget.
- **Trade-off:** admins need a separate query in step 6.

### 47. Same answer for missing and forbidden accounts (25 December)
- **Choices:** 403 for someone else's account; 404 for both cases
- **Chosen:** 404 with identical text
- **Why:** a different answer would reveal which account IDs exist.
- **Trade-off:** a caller who mixes up accounts gets a less helpful message.

### 48. Account list order (25 December)
- **Choices:** no fixed order; oldest first; newest first
- **Chosen:** oldest first, without pages
- **Why:** the order never jumps around, and a customer has only a few accounts.
- **Trade-off:** pages would be needed if someone opened thousands.

### 49. The balance rule runs at commit (25 December)
- **Choices:** check after each line; check once at commit
- **Chosen:** at commit
- **Why:** after the first line an entry is always unbalanced, so an earlier check would refuse
  every entry.
- **Trade-off:** the error appears only at the end, so code must handle errors from the commit.

### 50. History is protected twice (25 December)
- **Choices:** permissions only; triggers only; both
- **Chosen:** both
- **Why:** permissions stop the service. The triggers also stop mistakes made as `ledger_owner`.
- **Trade-off:** `ledger_owner` can still remove a trigger, so this is not tamper-proof.

### 51. Ledger tests really save their data (25 December)
- **Choices:** roll back after each test; commit
- **Chosen:** commit, using correct deposits only
- **Why:** the balance rule runs only at commit, so a rolled-back test would never reach it.
- **Trade-off:** the entries stay in the temporary test database until it is removed.

### 52. Three extra ledger rules (25 December)
- **Choices:** trust the Java code and find mistakes later by reconciliation; have the database
  refuse them
- **Chosen:** the database refuses them: new accounts start at 0, an account appears once per
  entry, and customer lines need a balance after them of at least 0
- **Why:** bad data is stopped before it is saved, even if the Java code has a bug.
- **Trade-off:** more logic in the database, and two more small checks for every line.

### 53. A new migration instead of editing V3 (25 December)
- **Choices:** edit V3; add V4
- **Chosen:** add V4
- **Why:** V3 has already run. Flyway refuses to start if a finished migration is changed.
- **Trade-off:** the ledger rules are spread over two files.

### 54. Test teller in local mode (25 December)
- **Choices:** one user with every role; a second local setting; a request header
- **Chosen:** the header `X-Test-User: teller`, only in local mode
- **Why:** customers and tellers must stay different people, and no restart is needed.
- **Trade-off:** temporary code, removed in step 6.

### 55. User ID and role are checked in one call (25 December)
- **Choices:** separate calls for the user ID and the role; one combined call
- **Chosen:** `requireRole` checks the role and returns the ID
- **Why:** an endpoint cannot use the ID and forget the role.
- **Trade-off:** endpoints open to two roles will need a small addition in step 6.

### 56. Moving money requires a transaction (25 December)
- **Choices:** trust callers to start one; have the posting code refuse to run without one
- **Chosen:** refuse, using `MANDATORY`
- **Why:** ledger lines and the balance can never be saved separately by mistake.
- **Trade-off:** none of note.

### 57. No lock yet (25 December)
- **Choices:** add the lock now; show the problem first
- **Chosen:** show the problem first, in step 4
- **Why:** a test that fails without the lock proves the lock is needed and works.
- **Trade-off:** until then, simultaneous requests on one account are not safe.

### 58. The destination is checked before the sender's status and funds (26 December)
- **Choices:** check the sender first; check the destination first
- **Chosen:** the destination first
- **Why:** someone sending more than they have would otherwise get "not enough money" for a
  frozen account and "unavailable" for a missing one, and could tell them apart.
- **Trade-off:** a sender with two problems hears about the destination first.

### 59. The settlement account counts as a missing destination (26 December)
- **Choices:** a separate error; the same error as a missing account
- **Chosen:** the same error, `DESTINATION_UNAVAILABLE`
- **Why:** customers must not move money into the bank's own account or learn its number.
- **Trade-off:** none of note.

### 60. One query decides who may view a transfer (26 December)
- **Choices:** load the transfer, then check in Java; make ownership part of the query
- **Chosen:** part of the query. A missing transfer, someone else's transfer and a deposit all
  give the same 404
- **Why:** nobody else's data is loaded, and the answer does not reveal which IDs exist.
- **Trade-off:** the posting code reads the account owner, and admins need another query in step 6.

### 61. A new transfer's address is in the reply (26 December)
- **Choices:** only the body; also a `Location` header
- **Chosen:** also the header, as for accounts
- **Why:** it is the usual way to say where a new item can be read.
- **Trade-off:** deposits do not have it, because they have no address to read them at.

### 62. Payment tests share one base class (26 December)
- **Choices:** copy the helper methods; share them
- **Chosen:** share them in `PaymentTest`
- **Why:** every payment test then also checks that all balances match the ledger.
- **Trade-off:** a reader must open two files to follow a test.

### 63. Account history is served by the payment module (26 December)
- **Choices:** let the account module read the ledger; serve it from the payment module
- **Chosen:** the payment module, with the query in the posting module
- **Why:** the account module may not use postings, and this keeps that rule unbroken.
- **Trade-off:** one address under `/accounts` is not in the account module.

### 64. Older history is found by line ID, not page number (26 December)
- **Choices:** page numbers; "lines before this ID"
- **Chosen:** lines before an ID, as in the design
- **Why:** new payments would shift page numbers, so a line could appear twice.
- **Trade-off:** no jumping to a page. Line IDs count up across the whole bank, so a customer
  could guess how busy it is.

### 65. A wrong limit is refused (26 December)
- **Choices:** quietly use 100 when more is asked; refuse with 400
- **Chosen:** refuse
- **Why:** a caller asking for 500 would otherwise think 100 lines were everything.
- **Trade-off:** callers must handle the error.

### 66. A frozen account's history stays readable (26 December)
- **Choices:** hide it; keep showing it to its owner
- **Chosen:** keep showing it
- **Why:** freezing stops money from moving, and reading moves nothing.
- **Trade-off:** none of note.

### 67. Test admin in local mode (26 December)
- **Choices:** wait for real login; accept `X-Test-User: admin`
- **Chosen:** accept the header, only in local mode
- **Why:** reconciliation can be used and tested now, and customers and tellers stay locked out.
- **Trade-off:** temporary code, removed in step 6.

### 68. Reconciliation reports problems but never repairs them (26 December)
- **Choices:** correct wrong balances automatically; only report
- **Chosen:** only report, with a count for each check
- **Why:** a wrong number is a sign of a bug. Correcting it quietly would hide the cause.
- **Trade-off:** a person must investigate, and the counts do not say which account is wrong.

### 69. All four checks see the same moment (26 December)
- **Choices:** each check reads the latest data; one snapshot for all
- **Chosen:** one snapshot, using `REPEATABLE READ`
- **Why:** the four counts then describe one state of the ledger, matching `checkedAt`.
- **Trade-off:** a long report makes PostgreSQL keep old row versions until it ends.
- **Corrected 27 December:** the first reason given here was that a payment between two checks
  could look like an error. That was wrong: each check is one query, and one query already sees
  one moment. A test without the snapshot raised no false alarm in 67 reports.

### 70. The report counts problems and still answers 200 (26 December)
- **Choices:** an error status when the ledger is wrong; 200 with `balanced: false`
- **Chosen:** 200
- **Why:** the check itself worked, and the counts are the answer.
- **Trade-off:** monitoring must read `balanced`, not only the status.

### 71. Damaged ledgers are tested inside a rollback (26 December)
- **Choices:** save bad data in a separate database; damage, check and roll back
- **Chosen:** roll back
- **Why:** the database refuses unbalanced entries only at commit, so bad data can exist until
  then, and nothing wrong is ever saved.
- **Trade-off:** the checks run inside the test's transaction, not their own.

### 72. Every payment test ends with reconciliation (26 December)
- **Choices:** keep the smaller balance check; use the real report
- **Chosen:** the real report
- **Why:** it checks all four rules, not one.
- **Trade-off:** one real mistake can make many later tests fail, because history stays.

### 73. Swagger UI comes at the end of step 6 (26 December)
- **Choices:** now; at the end of step 6; step 8
- **Chosen:** the end of step 6
- **Why:** the design includes it but gave it no step. After login works, it is set up only once.
- **Trade-off:** requests are typed by hand until then.

### 74. Load tests send real HTTP requests (27 December)
- **Choices:** call the Java code directly; send HTTP requests to the running service
- **Chosen:** HTTP requests from up to 20 threads that start together
- **Why:** this tests the whole path a real client uses, including error replies.
- **Trade-off:** slower, and the rate limits of step 6 will need a higher setting in this test.

### 75. Random transfers with a printed seed (27 December)
- **Choices:** a fixed list; random transfers; random transfers that print their seed
- **Chosen:** random, printing the seed on failure
- **Why:** each run tries new combinations, and the seed recreates the same list of transfers.
- **Trade-off:** thread timing still differs, so a failure may not repeat exactly.

### 76. The failing tests are saved together with the fix (27 December)
- **Choices:** push the failing tests now; push them with the locks
- **Chosen:** with the locks
- **Why:** the build on GitHub stays green.
- **Trade-off:** the history does not show the failure, so the results are recorded here.

Results without locks, 27 December:

| Test | Correct result | Actual result |
| --- | --- | --- |
| Two $80 withdrawals from $100, 50 rounds | one succeeds | both succeeded in 46 rounds |
| 200 deposits of $1 | $200 | $23 |
| 1,000 transfers over 20 accounts holding $2,000, 10 runs | $2,000 | $2,364.07 to $3,949.59; all 10 runs wrong |

The transfers also caused 26 deadlocks in 10,000 requests, each answered with a 500 error.

### 77. The lock is taken before the balance is read (27 December)
- **Choices:** lock just before saving; lock first, then read
- **Chosen:** lock and read in one query, and hold the lock until commit
- **Why:** a decision made from an old balance is wrong, however carefully it is saved.
- **Trade-off:** payments on one account run one at a time.

### 78. Accounts are always locked in the order of their IDs (27 December)
- **Choices:** sender first; lowest ID first
- **Chosen:** lowest ID first, in one query
- **Why:** opposite transfers then wait for each other instead of blocking each other.
- **Trade-off:** none of note.

### 79. `FOR NO KEY UPDATE` instead of `FOR UPDATE` (27 December)
- **Choices:** the strongest row lock; the slightly weaker one
- **Chosen:** the weaker one, as in the design
- **Why:** it still stops other payments, but does not block new ledger lines that only refer to
  the account.
- **Trade-off:** less familiar.

### 80. The 2-second limit is a connection setting (27 December)
- **Choices:** set it in every transaction; set it once for each database connection
- **Chosen:** once per connection, in `application.yaml`
- **Why:** no payment can forget it, and it costs no extra database call.
- **Trade-off:** it applies to every query of the service, not only payments.

### 81. A busy account gives 503 with `Retry-After: 1` (27 December)
- **Choices:** wait without a limit; give up and tell the caller when to try again
- **Chosen:** give up. A lock timeout is not retried by the service, only a deadlock is
- **Why:** waiting requests use up the 10 database connections. After a timeout the account is
  probably still busy, but after a deadlock the other request can finish at once.
- **Trade-off:** callers must handle "try again".

### 82. Lock order and retry are tested separately (27 December)
- **Choices:** only the load test; also tests that hold a lock themselves
- **Chosen:** both
- **Why:** the retry could hide a wrong lock order, so the load test alone would still pass.
- **Trade-off:** these tests are slower, because they wait for real timeouts.

Results with locks, 27 December, for the same tests as in decision 76: only one withdrawal
succeeded in all 50 rounds, all 200 deposits were counted, and the 10 transfer runs kept every
cent, with no deadlocks in 10,000 transfers.

### 83. Reconciliation is tested during transfers (27 December)
- **Choices:** only a load test; also a test that stops the report halfway
- **Chosen:** both
- **Why:** the load test proves there are no false alarms, but it also passes without the snapshot.
  Only the second test proves that all checks see the same moment.
- **Trade-off:** the second test locks a whole table, which is only acceptable in a test database.

### 84. Keys are kept, not deleted after some time (27 December)
- **Choices:** delete after 24 hours; delete after a long, published time limit; keep
- **Chosen:** keep, as in the design. The service has no permission to delete them
- **Why:** nobody can tell when the last copy of a request has arrived. A copy that arrives after
  its key is deleted would pay twice.
- **Trade-off:** the table keeps growing. If it gets too big, delete old saved replies first and
  keep the keys and fingerprints.

### 85. The key is saved in the same transaction as the money (27 December)
- **Choices:** save the key before or after the payment; save them together
- **Chosen:** together
- **Why:** after a crash, either both exist or neither does, so trying again is always safe.
- **Trade-off:** a copy that arrives meanwhile waits up to 2 seconds, then gets 409.

### 86. Refusals are returned inside the service, not thrown (27 December)
- **Choices:** throw, which cancels the transaction; return the refusal, then throw outside
- **Chosen:** return it
- **Why:** a cancelled transaction would forget the key. A late copy of a refused payment could
  then succeed.
- **Trade-off:** the posting code must refuse before it writes anything. If it did not, the
  database's balance rule would still stop the commit.

### 87. A repeated error gets a new correlation ID (27 December)
- **Choices:** save the whole error; save only its code and text
- **Chosen:** only the code and text
- **Why:** the ID in the reply then matches the log of the request that was just sent.
- **Trade-off:** a repeated error is not identical to the first in that one field.

### 88. Refusals that use up a key, and those that do not (27 December)
- **Choices:** save every error; save only decisions about the payment itself
- **Chosen:** save 422 refusals: not enough money, frozen, unavailable destination, same account
- **Why:** after a typing mistake (400), a wrong account (403 or 404) or a busy moment (409 or
  503), the caller should be able to correct it or try again with the same key.
- **Trade-off:** callers need a new key after a 422, even once the problem is solved.

### 89. The audit record is saved with the action (27 December)
- **Choices:** write it to a log file; save it afterwards; save it in the same transaction
- **Chosen:** the same transaction
- **Why:** nothing can happen without a record, and no record can describe something that was
  cancelled.
- **Trade-off:** if the audit table fails, payments stop too.

### 90. What the audit log records (27 December)
- **Choices:** every request; only successful actions; actions and refused payments
- **Chosen:** opened accounts, payments made, and payments refused with 422
- **Why:** these are decisions about money. The design does not save typing mistakes, wrong
  accounts (404) or a busy service.
- **Trade-off:** someone trying other people's accounts leaves no audit record.

### 91. A repeated request is recorded once (27 December)
- **Choices:** record every copy; only the first
- **Chosen:** only the first
- **Why:** a copy does nothing, so two records would look like two payments.
- **Trade-off:** the log does not show how often a request was repeated.

### 92. A refused payment points to the account, not to a payment (27 December)
- **Choices:** leave the target empty; use the account
- **Chosen:** the account being charged or served
- **Why:** no payment exists to point to. For a transfer this is the sender's account.
- **Trade-off:** the destination that was asked for is not in the record.

### 93. Audit records are never changed or removed (27 December)
- **Choices:** allow clean-up; the same protection as the ledger
- **Chosen:** the same: no permission for the service, and a trigger that also stops the owner
- **Why:** a record that can be edited proves nothing.
- **Trade-off:** the table keeps growing, and user IDs in it stay. Real banks set a time limit.

### 94. The database decides which copy is first (27 December)
- **Choices:** look for the key in Java, then add it; let the unique rule in the database decide
- **Chosen:** the database
- **Why:** 50 copies can all look at the same moment and all find nothing. Only one can insert.
- **Trade-off:** the other copies wait for the first to finish, holding database connections.

Results for 50 identical $1 transfers at once, 10 runs:

| | Transfers made | Money moved |
| --- | --- | --- |
| Without the unique rule | 50 in every run | $50 |
| With it | 1 in every run | $1 |

### 95. Known risks are written down before they are solved (27 December)
- **Choices:** fix everything now; keep risks in mind; write them down with a time to decide
- **Chosen:** write them down. The README lists the limits that affect users
- **Why:** an honest limit is safer than one nobody mentions, and the schedule stays realistic.
- **Trade-off:** some risks remain in version 1.

### 96. The deadlock test reads the service's log (27 December)
- **Choices:** wait longer for PostgreSQL's deadlock counter; check the service's own log message
- **Chosen:** the log message
- **Why:** the counter is updated with a delay, and a build failed on GitHub because of it. The
  message is always written before the reply, so no waiting is needed.
- **Trade-off:** the test must change if the message changes.

### 97. Keycloak runs in Docker, for practice only (29 December)
- **Choices:** a hosted login service; Keycloak with its own small storage; Keycloak in our
  PostgreSQL
- **Chosen:** Keycloak 26.8.4 in practice mode (`start-dev`) with its own storage
- **Why:** it starts with one command and stays away from the bank's data.
- **Trade-off:** not safe for the internet. Step 8 needs the production mode, HTTPS and a real
  database. It also uses about 650 MB of memory.

### 98. Login settings are in a file, passwords are not (29 December)
- **Choices:** click the settings together by hand; keep them in a file
- **Chosen:** `keycloak/bankledger-realm.json`, which takes the password from `.env`
- **Why:** everyone gets the same setup, and changes can be reviewed.
- **Trade-off:** the file is read only when the realm does not exist yet.

### 99. Four test users with fixed IDs and one shared password (29 December)
- **Choices:** new random IDs; fixed IDs. One password; one for each user
- **Chosen:** fixed IDs and one shared password
- **Why:** accounts belong to a user ID. With fixed IDs, resetting Keycloak does not leave
  accounts without an owner. One password is enough for practice.
- **Trade-off:** these users must never exist on a public server.

### 100. A separate login client for the command line (29 December)
- **Choices:** only browser login; also login by sending a user name and password
- **Chosen:** the second, in its own client `bankledger-practice`
- **Why:** requests can be tried from a terminal before the web page exists.
- **Trade-off:** this kind of login is outdated, because the program sees the password. It must be
  removed before going live.

### 101. Tokens last 5 minutes and name who they are for (29 December)
- **Choices:** long or short tokens; with or without an audience
- **Chosen:** 5 minutes, with the audience `bank-ledger-api`
- **Why:** a stolen token is soon useless, and a token made for another program can be refused.
- **Trade-off:** callers must fetch a new token often.

### 102. Every address is closed unless it is opened on purpose (30 December)
- **Choices:** list the addresses that need login; list the ones that do not
- **Chosen:** only the health check is public. Everything else needs a token
- **Why:** a forgotten new address is then closed, not open.
- **Trade-off:** even a mistyped address answers 401 without a token.

### 103. The pretend users are gone (30 December)
- **Choices:** keep `X-Test-User` for local work; remove it and local mode
- **Chosen:** remove both. The service now listens only on this computer by default
- **Why:** a second way in could one day be left on by mistake.
- **Trade-off:** trying things by hand needs a token. Accounts opened by the old pretend user stay
  in local databases, but nobody can open them.

### 104. Tests sign their own tokens (30 December)
- **Choices:** start Keycloak in the tests; switch the token checks off; sign tokens with a test key
- **Chosen:** a test key, checked by the same code and settings as real tokens
- **Why:** it is fast, and it also allows forged, expired and wrong tokens to be tested.
- **Trade-off:** a change in Keycloak itself is not noticed. It was tried by hand once.

### 105. A test finds all endpoints by itself (30 December)
- **Choices:** a list written by hand; ask Spring for every endpoint
- **Chosen:** ask Spring, then try each without a token, with a forged one and without a role
- **Why:** a new endpoint without a role check fails the build.
- **Trade-off:** which role is right for each endpoint is still a list written by hand.

### 106. If Keycloak cannot be reached, tokens are refused with 500 (30 December)
- **Choices:** trust the token anyway; 401; 500
- **Chosen:** 500, with the usual error format
- **Why:** an unchecked token must never be trusted, and 401 would tell the caller to log in again,
  which would not help.
- **Trade-off:** the service depends on Keycloak. It keeps the public keys for a while, so a short
  outage is often not noticed.

### 107. Freezing changes only the status, with plain SQL (30 December)
- **Choices:** save the whole account with JPA; change one column with SQL
- **Chosen:** SQL, as in the design
- **Why:** saving the whole account could overwrite the balance with an old value.
- **Trade-off:** two ways of writing to one table.

### 108. A freeze waits its turn (30 December)
- **Choices:** a separate lock; use the account's row lock
- **Chosen:** the row lock that payments also use
- **Why:** a running payment finishes first, and every later one sees the new status. After the
  admin gets the reply, no more money moves.
- **Trade-off:** on a very busy account the admin may get `BUSY` and must try again.

### 109. The reason for a freeze is stored in the audit log (30 December)
- **Choices:** a column on the account; a new column `note` in the audit log
- **Chosen:** `note`, added by migration V7
- **Why:** every freeze and unfreeze keeps its own reason, and nobody can change it.
- **Trade-off:** the account itself does not show why it is frozen.

### 110. Freezing twice changes nothing (30 December)
- **Choices:** an error; success without a change
- **Chosen:** success, and no second record
- **Why:** an admin who repeats a request gets what they wanted.
- **Trade-off:** the second reason is not saved.

### 111. Admins may look at everything, but not pay (30 December)
- **Choices:** admins see nothing private; they see accounts, histories and transfers
- **Chosen:** they see them, by ID
- **Why:** an admin must be able to investigate before freezing.
- **Trade-off:** admins see private data, and looking is not recorded yet.

### 112. Attempts on other people's data are recorded (30 December)
- **Choices:** no record; record every "not found"; record only when the data really exists
- **Chosen:** only when it exists, as `ACCESS_DENIED` in the audit log
- **Why:** someone trying other accounts can now be found. The caller sees the same 404 as before.
- **Trade-off:** honest mistakes are recorded too, reading now sometimes writes, and a very
  careful caller might measure the extra time.

### 113. One place decides who may use an account (30 December)
- **Choices:** an owner check in each query; one shared check
- **Chosen:** `AccountAccess`, which replaces the query from decision 46
- **Why:** the check, the admin exception and the record of the attempt can never drift apart.
- **Trade-off:** the account is now read after the check, so code that skips the check would
  see it. The tests for every address protect against this.

### 114. Rate limits with Bucket4j, in memory (30 December)
- **Choices:** write our own counter; Bucket4j in memory; a shared store such as Redis
- **Chosen:** Bucket4j 8.24.0 in memory, with the version fixed in `pom.xml`
- **Why:** counting correctly under simultaneous requests is easy to get wrong, and one running
  copy of the service needs no shared store.
- **Trade-off:** a restart resets the limits, and a second copy would count separately.

### 115. The limit refills steadily (30 December)
- **Choices:** a fresh limit at the start of each minute; steady refill
- **Chosen:** steady refill: one payment every 2 seconds, one read every half second
- **Why:** a caller who hits the limit waits 2 seconds at most, not up to a minute.
- **Trade-off:** someone who starts with a full limit can send up to 60 payments in their first
  minute: 30 at once and 30 while it refills.

### 116. Everything that is not a read counts as a change (30 December)
- **Choices:** limit only the three payment addresses to 30; limit every change to 30
- **Chosen:** every change, also opening and freezing accounts
- **Why:** a new endpoint gets the strict limit by itself, so nobody can forget it.
- **Trade-off:** an admin can freeze only about 30 accounts a minute.

### 117. The limit is checked after the login and before everything else (30 December)
- **Choices:** before the token check, per internet address; after it, per user
- **Chosen:** after it, per user. Refused requests, such as a wrong role, count too
- **Why:** if bad tokens counted, anyone could lock a customer out by using their name. Checking
  before the database work means a refused request costs almost nothing, saves no key and can be
  sent again with the same key.
- **Trade-off:** requests without a valid login are not limited. Requests over the limit are not
  written to the audit log.

### 118. Other tests use raised limits, one test uses the real ones (30 December)
- **Choices:** switch limits off in tests; raise them; keep them everywhere
- **Chosen:** raise them, and let `RateLimitTest` read the real values from `application.yaml`
- **Why:** the load tests send thousands of requests as one user. A wrong number in the settings
  still makes a test fail.
- **Trade-off:** `RateLimitTest` starts the service once more, which takes some seconds.

### 119. Swagger UI opens without a login (30 December)
- **Choices:** behind the login; open to everyone; no web page
- **Chosen:** open, but only the page and the API description. Every request on it needs a token
- **Why:** the login button is on the page, so the page must open first. It shows nothing secret; the
  code is public anyway.
- **Trade-off:** anyone who reaches the service can read which endpoints exist.

### 120. The web page has its own login client, with PKCE (30 December)
- **Choices:** ask for the password on our page; use `bankledger-practice`; a new client
- **Chosen:** a new client, `bankledger-web`. Keycloak asks for the password and sends back a code,
  which the page swaps for a token. PKCE makes a stolen code useless
- **Why:** our page never sees the password. Keycloak sends codes to one exact address only.
- **Trade-off:** it works only at `http://localhost:8080`. Step 8 must add the real address.

### 121. The API description comes from the code (30 December)
- **Choices:** write it by hand; let springdoc 3.3.1 read it from the code
- **Chosen:** springdoc, plus one short sentence with the role for each endpoint
- **Why:** it cannot forget an endpoint. A test compares it with the real endpoints.
- **Trade-off:** the sentences are written by hand and could become wrong. The input rules, such as
  the highest amount, are not shown; a wrong value gets a clear error.

### 122. `before` has no default value any more (30 December)
- **Choices:** keep the highest possible number as the default; no default
- **Chosen:** no default, which still means "start with the newest line"
- **Why:** browsers cannot hold such a large number exactly, so the web page would have sent a wrong one.
- **Trade-off:** none known; requests work as before.

### 123. An existing Keycloak gets the new client by a partial import (30 December)
- **Choices:** delete Keycloak's storage and start again; click it together; import what is missing
- **Chosen:** import what is missing, with one command in the README
- **Why:** the settings file is read only on the first start, and deleting the storage would lose
  users that were added by hand.
- **Trade-off:** one extra step for whoever already ran the project.

### 124. Wait at most 3 seconds for a database connection (31 December)
- **Choices:** keep 30 seconds; wait 3 seconds, then 503 `BUSY`; only add more connections
- **Chosen:** 3 seconds, then 503 with `Retry-After: 1`
- **Why:** the old reply was a 500 after 30 seconds, which looks like a bug. Without a connection nothing
  has changed, so the request can be repeated with the same key.
- **Trade-off:** in a rush, some requests are refused that a longer wait would have saved. A database
  that is really down is still a 500 with an error in the log, because that is a fault.

### 125. The pool stays at 10 until 15 is measured (31 December)
- **Choices:** 10 connections; 15 connections
- **Chosen:** 10 for now, and measure both with the load test before changing it
- **Why:** a number should be changed because of a result, not a guess.
- **Trade-off:** 15 was faster here, so 10 gives up some speed for now.

Results for 1,000 transfers over 20 accounts. The service was started 6 times, alternating the size,
with 9 measured runs per row. Each cell shows the middle result, with the lowest and highest:

| Callers at once | Connections | Transfers per second | Typical reply (ms) | Slowest 1% begin at (ms) |
| --- | --- | --- | --- | --- |
| 20 | 10 | 327 (320 to 370) | 51 (48 to 56) | 152 (117 to 177) |
| 20 | 15 | 395 (353 to 442) | 41 (39 to 45) | 192 (130 to 248) |
| 50 | 10 | 346 (283 to 373) | 130 (124 to 162) | 293 (250 to 415) |
| 50 | 15 | 415 (321 to 518) | 100 (85 to 133) | 280 (235 to 364) |

No request was refused as busy, and no money was lost in any run. The service, the database and the
callers shared one laptop with 12 processor threads, so a small server may give different results.

### 126. Keep 10 connections and measure again on the server (31 December)
- **Choices:** change to 15 now; keep 10 and measure again in step 8
- **Chosen:** keep 10
- **Why:** 10 is fast enough for a demo, and the numbers in decision 125 come from a laptop, not from the
  server that will run the service.
- **Trade-off:** about 20% less speed on this laptop until then.

### 127. A test guards the borders between modules (31 December)
- **Choices:** only an agreement; split the code into separate Maven projects; a test
- **Chosen:** a test with Spring Modulith 2.2.0
- **Why:** an agreement is forgotten sooner or later. Separate projects are a lot of setup for a service
  this small.
- **Trade-off:** it checks Java code only. It does not notice when a module reads or changes another
  module's tables with SQL.

### 128. The allowed connections are a table in the test (31 December)
- **Choices:** notes in each module's own code; one table in the test
- **Chosen:** one table in `ModuleTest`
- **Why:** all rules can be read in one place, and the library stays out of the running service.
- **Trade-off:** someone can change the table together with the code. That shows clearly in the commit.

### 129. Three scans run on GitHub (1 January)
- **Choices:** no scans; one large tool on its own server; three small tools
- **Chosen:** CodeQL for our code, Trivy for the libraries, gitleaks for secrets
- **Why:** each looks for a different kind of problem, and none needs a server.
- **Trade-off:** the builds do more work, and false alarms must be checked by a person.

### 130. Scan tools are fixed to a fingerprint (1 January)
- **Choices:** a version name such as `v7`; the exact fingerprint
- **Chosen:** the fingerprint, with the version name beside it
- **Why:** a version name can later be moved to other code. This happened to Trivy's GitHub action in
  March 2026, and one Trivy version was harmful too.
- **Trade-off:** updates do not arrive by themselves. Someone must raise the versions by hand.

### 131. Which findings stop the build (1 January)
- **Choices:** every finding; only serious ones that can be fixed
- **Chosen:** any secret stops it. A library stops it if the weakness is high or critical and a fixed
  version exists. CodeQL only reports, on the repository's Security page
- **Why:** a red build should mean "do something now". CodeQL has one known false alarm (133), which
  would make every build red.
- **Trade-off:** someone must look at the Security page, and weaknesses without a fix stay unnoticed
  in the build.

### 132. The finished jar is scanned, and every Monday again (1 January)
- **Choices:** scan `pom.xml`; scan the finished jar. Only after a push; also every week
- **Chosen:** the jar, after each push and every Monday
- **Why:** the jar holds exactly the libraries we ship. New weaknesses become known even when our code
  does not change.
- **Trade-off:** GitHub may switch off weekly runs when nothing happens in the repository for a long time.

### 133. CSRF protection stays off, although CodeQL warns (1 January)
- **Choices:** switch it on; leave it off and close the warning with a reason
- **Chosen:** leave it off
- **Why:** it protects logins that the browser sends by itself, such as cookies. Our token is added to
  each request on purpose, so another website cannot use it.
- **Trade-off:** if we ever use cookies for login, it must be switched on first.

### 134. The threat model is public and names the open risks (1 January)
- **Choices:** keep it private; publish only what is protected; publish everything
- **Chosen:** everything, in `docs/THREAT-MODEL.md`
- **Why:** the code is public, so hiding a gap protects nobody. An honest list shows what must be done
  before going live.
- **Trade-off:** readers see the weak points at once. That is acceptable while the service runs only on a
  developer's computer.

### 135. A small website is part of version 1 (1 January)
- **Choices:** go live with Swagger UI only; add a small website first
- **Chosen:** a website with four screens: log in, my accounts, account history, send money
- **In my words:** topping the project off with a website will help, and we are ahead of time.
- **Trade-off:** more code to test, and going live starts a little later.

### 136. Plain HTML and JavaScript, served by the service (1 January)
- **Choices:** a framework such as React with its own build; plain files
- **Chosen:** plain files in `src/main/resources/static`
- **Why:** four screens do not need a framework. There is one thing to start and one address.
- **Trade-off:** a much larger website would become hard to manage this way.

### 137. Login tokens stay in the page's memory (1 January)
- **Choices:** the browser's storage; a cookie; only memory
- **Chosen:** only memory
- **Why:** nothing is left behind after the page is closed, and there is no cookie that another website
  could misuse. After a reload, Keycloak usually still knows the user, so no password is needed.
- **Trade-off:** a reload takes a moment longer, because it goes through Keycloak again.

### 138. The website may run only its own code (1 January)
- **Choices:** no rule; a Content-Security-Policy header
- **Chosen:** the header. Only files from our address run, and the page may talk only to our service and
  Keycloak. Text from the service is never treated as HTML
- **Why:** if someone managed to put code into the page, the browser would refuse to run it. In a test,
  both injected scripts and sending data elsewhere were blocked.
- **Trade-off:** Swagger UI cannot follow this rule, so the rule covers only the website.

### 139. The website has its own login client (1 January)
- **Choices:** share `bankledger-web` with Swagger UI; a new client
- **Chosen:** a new client, `bankledger-site`, with PKCE and one exact return address
- **Why:** Swagger UI can later be switched off without touching the website.
- **Trade-off:** one more client to set up on the server. An existing Keycloak needs the import command
  from the README once more.
