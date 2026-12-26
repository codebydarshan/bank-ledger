package com.bankledger.posting;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.bankledger.DatabaseTest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The balance rule runs at commit, so these tests really commit instead of rolling back.
 * Saved entries can never be removed, so the ones that succeed must be correct deposits.
 */
class LedgerTablesTest extends DatabaseTest {

    private static final UUID SETTLEMENT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String CHECK_VIOLATION = "23514";
    private static final String RESTRICT_VIOLATION = "23001";

    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TransactionTemplate transaction;

    private final UUID entry = UUID.randomUUID();
    private final UUID customer = UUID.randomUUID();

    @BeforeEach
    void openCustomerAccount() {
        openAccount(customer);
    }

    private void openAccount(UUID id) {
        jdbc.sql("""
                INSERT INTO accounts
                    (id, account_number, kind, owner_subject, type, currency, status, balance_cents)
                VALUES (?, ?, 'CUSTOMER', 'ledger-test', 'CHEQUING', 'CAD', 'ACTIVE', 0)
                """)
                .params(id, Long.toString(
                        ThreadLocalRandom.current().nextLong(100_000_000_000L, 1_000_000_000_000L)))
                .update();
    }

    @Test
    void balancedEntryIsSaved() {
        saveDeposit();

        assertThat(countLines()).isEqualTo(2);
    }

    @Test
    void unbalancedEntryIsRefused() {
        assertRefusedAtCommit("is unbalanced", () -> {
            addEntry(2);
            addLine(SETTLEMENT, "DEBIT", 100);
            addLine(customer, "CREDIT", 90);
        });
    }

    @Test
    void linesAllOnOneSideAreRefused() {
        assertRefusedAtCommit("is unbalanced", () -> {
            addEntry(2);
            addLine(SETTLEMENT, "DEBIT", 100);
            addLine(customer, "DEBIT", 100);
        });
    }

    @Test
    void entryWithoutLinesIsRefused() {
        assertRefusedAtCommit("has 0 lines, expected 2", () -> addEntry(2));
    }

    @Test
    void wrongLineCountIsRefused() {
        assertRefusedAtCommit("has 2 lines, expected 3", () -> {
            addEntry(3);
            addLine(SETTLEMENT, "DEBIT", 100);
            addLine(customer, "CREDIT", 100);
        });
    }

    @Test
    void balancedLinesCannotBeAddedLater() {
        saveDeposit();
        UUID other = UUID.randomUUID();
        UUID another = UUID.randomUUID();
        openAccount(other);
        openAccount(another);

        var error = databaseErrorFrom(() -> transaction.executeWithoutResult(status -> {
            addLine(other, "DEBIT", 50);
            addLine(another, "CREDIT", 50);
        }));

        assertThat(error.getSQLState()).isEqualTo(CHECK_VIOLATION);
        assertThat(error.getMessage()).contains("has 4 lines, expected 2");
        assertThat(countLines()).isEqualTo(2);
    }

    // CASCADE is needed because ledger_entries refers to journal_entries.
    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE journal_entries SET description = 'changed'",
            "DELETE FROM journal_entries",
            "TRUNCATE journal_entries CASCADE",
            "UPDATE ledger_entries SET amount_cents = 1",
            "DELETE FROM ledger_entries",
            "TRUNCATE ledger_entries"
    })
    void historyCannotBeChangedByTheServiceOrTheOwner(String sql) {
        saveDeposit();

        assertThat(databaseErrorFrom(() -> jdbc.sql(sql).update()).getSQLState())
                .isEqualTo(PERMISSION_DENIED);
        assertThat(databaseErrorFrom(() -> asOwner().sql(sql).update()).getSQLState())
                .isEqualTo(RESTRICT_VIOLATION);
        assertThat(countLines()).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({
            "journal_entries_type_valid,         'GIFT', 2, 10",
            "journal_entries_line_count_minimum, 'DEPOSIT', 1, 10",
            "journal_entries_description_length, 'DEPOSIT', 2, 141"
    })
    void badEntryIsRefused(String rule, String type, int lineCount, int descriptionLength) {
        assertThat(databaseErrorFrom(() -> addEntry(type, lineCount, "x".repeat(descriptionLength)))
                .getMessage()).contains("\"" + rule + "\"");
    }

    @ParameterizedTest
    @CsvSource({
            "ledger_entries_direction_valid, UP, 100",
            "ledger_entries_amount_positive, CREDIT, 0",
            "ledger_entries_amount_positive, CREDIT, -5"
    })
    void badLineIsRefused(String rule, String direction, long amountCents) {
        assertRefused(rule, () -> {
            addEntry(2);
            addLine(customer, direction, amountCents);
        });
    }

    @Test
    void lineForUnknownAccountIsRefused() {
        assertRefused("ledger_entries_account_id_fkey", () -> {
            addEntry(2);
            addLine(UUID.randomUUID(), "CREDIT", 100);
        });
    }

    @Test
    void sameAccountTwiceInOneEntryIsRefused() {
        assertRefused("ledger_entries_account_once", () -> {
            addEntry(2);
            addLine(customer, "DEBIT", 100);
            addLine(customer, "CREDIT", 100);
        });
    }

    @Test
    void negativeBalanceAfterIsRefused() {
        assertRefused("ledger_entries_balance_after_not_negative", () -> {
            addEntry(2);
            addLine(customer, "DEBIT", 100, -100L);
        });
    }

    @Test
    void customerLineWithoutBalanceAfterIsRefused() {
        assertRefused("a customer line needs balance_after_cents", () -> {
            addEntry(2);
            addLine(customer, "CREDIT", 100, null);
        });
    }

    @Test
    void settlementLineWithBalanceAfterIsRefused() {
        assertRefused("a settlement line must leave balance_after_cents empty", () -> {
            addEntry(2);
            addLine(SETTLEMENT, "DEBIT", 100, 100L);
        });
    }

    /** A correct $1.00 deposit, including the customer's new balance. */
    private void saveDeposit() {
        transaction.executeWithoutResult(status -> {
            addEntry(2);
            addLine(SETTLEMENT, "DEBIT", 100);
            addLine(customer, "CREDIT", 100);
            jdbc.sql("UPDATE accounts SET balance_cents = 100 WHERE id = ?").param(customer).update();
        });
    }

    private void assertRefusedAtCommit(String message, Runnable work) {
        boolean[] reachedCommit = {false};
        var error = databaseErrorFrom(() -> transaction.executeWithoutResult(status -> {
            work.run();
            reachedCommit[0] = true;
        }));

        assertThat(reachedCommit[0]).as("only the commit should fail").isTrue();
        assertThat(error.getSQLState()).isEqualTo(CHECK_VIOLATION);
        assertThat(error.getMessage()).contains(message);
        assertNothingSaved();
    }

    private void assertRefused(String message, Runnable work) {
        var error = databaseErrorFrom(
                () -> transaction.executeWithoutResult(status -> work.run()));

        assertThat(error.getMessage()).contains(message);
        assertNothingSaved();
    }

    private void assertNothingSaved() {
        assertThat(countLines()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM journal_entries WHERE id = ?").param(entry)
                .query(Long.class).single()).isZero();
    }

    private void addEntry(int lineCount) {
        addEntry("DEPOSIT", lineCount, null);
    }

    private void addEntry(String type, int lineCount, String description) {
        jdbc.sql("""
                INSERT INTO journal_entries (id, type, line_count, description, created_by)
                VALUES (:id, :type, :lineCount, :description, 'ledger-test')
                """)
                .param("id", entry).param("type", type).param("lineCount", lineCount)
                .param("description", description)
                .update();
    }

    private void addLine(UUID account, String direction, long amountCents) {
        addLine(account, direction, amountCents, account.equals(SETTLEMENT) ? null : amountCents);
    }

    private void addLine(UUID account, String direction, long amountCents, Long balanceAfterCents) {
        jdbc.sql("""
                INSERT INTO ledger_entries
                    (journal_entry_id, account_id, direction, amount_cents, balance_after_cents)
                VALUES (:entry, :account, :direction, :amount, :balanceAfter)
                """)
                .param("entry", entry).param("account", account).param("direction", direction)
                .param("amount", amountCents)
                .param("balanceAfter", balanceAfterCents)
                .update();
    }

    private long countLines() {
        return jdbc.sql("SELECT count(*) FROM ledger_entries WHERE journal_entry_id = ?").param(entry)
                .query(Long.class).single();
    }
}
