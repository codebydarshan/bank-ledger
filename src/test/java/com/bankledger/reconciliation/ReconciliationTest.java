package com.bankledger.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import com.bankledger.DatabaseTest;
import com.bankledger.reconciliation.ReconciliationService.Report;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Damages the ledger inside a transaction, runs the checks there, then rolls back. The database's
 * own balance rule never runs, because it waits for a commit.
 */
@ActiveProfiles("local")
class ReconciliationTest extends DatabaseTest {

    private static final UUID SETTLEMENT = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Value("${local.server.port}")
    private int port;
    @Autowired
    private ReconciliationService service;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TransactionTemplate transaction;

    private final UUID customer = UUID.randomUUID();
    private RestTestClient client;

    @BeforeEach
    void connect() {
        client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    }

    @Test
    void correctLedgerHasNoProblems() {
        assertProblems(0, 0, 0, 0, () -> {
            line(entry(2), SETTLEMENT, "DEBIT", 100, null);
            line(lastEntry, customer, "CREDIT", 100, 100L);
            line(entry(2), customer, "DEBIT", 30, 70L);
            line(lastEntry, SETTLEMENT, "CREDIT", 30, null);
            setBalance(70);
        });
    }

    @Test
    void entryWithUnequalSidesIsFound() {
        assertProblems(1, 0, 0, 1, () -> {
            line(entry(2), SETTLEMENT, "DEBIT", 90, null);
            line(lastEntry, customer, "CREDIT", 100, 100L);
            setBalance(100);
        });
    }

    @Test
    void entryWithoutLinesIsFound() {
        assertProblems(1, 0, 0, 0, () -> entry(2));
    }

    @Test
    void entryWithTheWrongNumberOfLinesIsFound() {
        assertProblems(1, 0, 0, 0, () -> {
            line(entry(3), SETTLEMENT, "DEBIT", 100, null);
            line(lastEntry, customer, "CREDIT", 100, 100L);
            setBalance(100);
        });
    }

    @Test
    void balanceChangedWithoutHistoryIsFound() {
        assertProblems(0, 1, 0, 0, () -> setBalance(500));
    }

    @Test
    void balanceThatMissedAPaymentIsFound() {
        assertProblems(0, 1, 0, 0, () -> {
            line(entry(2), SETTLEMENT, "DEBIT", 100, null);
            line(lastEntry, customer, "CREDIT", 100, 100L);
        });
    }

    /** $50, then a $20 credit that says $90 instead of $70. */
    @Test
    void balanceAfterThatDoesNotFollowIsFound() {
        assertProblems(0, 0, 1, 0, () -> {
            line(entry(2), SETTLEMENT, "DEBIT", 5000, null);
            line(lastEntry, customer, "CREDIT", 5000, 5000L);
            line(entry(2), SETTLEMENT, "DEBIT", 2000, null);
            line(lastEntry, customer, "CREDIT", 2000, 9000L);
            setBalance(7000);
        });
    }

    @Test
    void firstLineMustFollowFromZero() {
        assertProblems(0, 0, 1, 0, () -> {
            line(entry(2), SETTLEMENT, "DEBIT", 100, null);
            line(lastEntry, customer, "CREDIT", 100, 150L);
            setBalance(100);
        });
    }

    /**
     * Locks the accounts table, so the report stops after its first check. Then a balance is
     * damaged. The report must still describe the moment it started, when all was well.
     */
    @Test
    void allChecksSeeTheMomentTheReportStarted() throws Exception {
        openAccount();
        var dataSource = ownerDataSource();
        var owner = JdbcClient.create(dataSource);
        try {
            var running = new TransactionTemplate(new JdbcTransactionManager(dataSource)).execute(status -> {
                owner.sql("LOCK TABLE accounts IN ACCESS EXCLUSIVE MODE").update();
                var report = CompletableFuture.supplyAsync(service::check);
                waitUntilBlocked(owner);
                owner.sql("UPDATE accounts SET balance_cents = 500 WHERE id = ?").param(customer).update();
                return report;
            });

            assertThat(running.get(10, TimeUnit.SECONDS).balanced()).isTrue();
            assertThat(service.check().wrongBalances()).as("a new report sees the damage").isEqualTo(1);
        } finally {
            setBalance(0);
        }
    }

    private static void waitUntilBlocked(JdbcClient owner) {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!owner.sql("SELECT EXISTS (SELECT 1 FROM pg_locks WHERE NOT granted)")
                .query(Boolean.class).single()) {
            assertThat(System.nanoTime()).as("the report should be waiting").isLessThan(deadline);
            Thread.onSpinWait();
        }
    }

    @Test
    void adminSeesTheReport() {
        get("admin").expectStatus().isOk().expectBody()
                .jsonPath("$.length()").isEqualTo(6)
                .jsonPath("$.balanced").isEqualTo(true)
                .jsonPath("$.checkedAt").exists()
                .jsonPath("$.wrongEntries").isEqualTo(0)
                .jsonPath("$.wrongBalances").isEqualTo(0)
                .jsonPath("$.wrongBalancesAfter").isEqualTo(0)
                .jsonPath("$.wrongTotals").isEqualTo(0);
    }

    @ParameterizedTest
    @CsvSource({", 403, FORBIDDEN", "teller, 403, FORBIDDEN", "stranger, 401, UNAUTHENTICATED"})
    void everyoneElseIsRefused(String testUser, int status, String code) {
        get(testUser).expectStatus().isEqualTo(status).expectBody().jsonPath("$.code").isEqualTo(code);
    }

    private void assertProblems(long entries, long balances, long balancesAfter, long totals, Runnable changes) {
        Report report = transaction.execute(status -> {
            status.setRollbackOnly();
            openAccount();
            changes.run();
            return service.check();
        });

        assertThat(report).isEqualTo(
                new Report(report.checkedAt(), entries, balances, balancesAfter, totals));
        assertThat(report.balanced()).isEqualTo(entries + balances + balancesAfter + totals == 0);
    }

    private RestTestClient.ResponseSpec get(String testUser) {
        var request = client.get().uri("/api/v1/admin/reconciliation");
        if (testUser != null) {
            request.header("X-Test-User", testUser);
        }
        return request.exchange();
    }

    private UUID lastEntry;

    private UUID entry(int lineCount) {
        lastEntry = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO journal_entries (id, type, line_count, created_by)
                VALUES (?, 'DEPOSIT', ?, 'reconciliation-test')
                """).params(lastEntry, lineCount).update();
        return lastEntry;
    }

    private void line(UUID entry, UUID account, String direction, long cents, Long balanceAfter) {
        jdbc.sql("""
                INSERT INTO ledger_entries
                    (journal_entry_id, account_id, direction, amount_cents, balance_after_cents)
                VALUES (:entry, :account, :direction, :cents, :balanceAfter)
                """)
                .param("entry", entry).param("account", account).param("direction", direction)
                .param("cents", cents).param("balanceAfter", balanceAfter)
                .update();
    }

    private void openAccount() {
        jdbc.sql("""
                INSERT INTO accounts
                    (id, account_number, kind, owner_subject, type, currency, status, balance_cents)
                VALUES (?, ?, 'CUSTOMER', 'reconciliation-test', 'CHEQUING', 'CAD', 'ACTIVE', 0)
                """).params(customer, Long.toString(
                        ThreadLocalRandom.current().nextLong(100_000_000_000L, 1_000_000_000_000L))).update();
    }

    private void setBalance(long cents) {
        jdbc.sql("UPDATE accounts SET balance_cents = ? WHERE id = ?").params(cents, customer).update();
    }
}
