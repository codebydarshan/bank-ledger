package com.bankledger.reconciliation;

import java.time.Clock;
import java.time.Instant;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Proves that the whole ledger adds up. It only reads, and never repairs anything. */
@Service
class ReconciliationService {

    /** How many problems each check found. */
    record Report(Instant checkedAt, long wrongEntries, long wrongBalances, long wrongBalancesAfter,
            long wrongTotals) {

        boolean balanced() {
            return wrongEntries == 0 && wrongBalances == 0 && wrongBalancesAfter == 0 && wrongTotals == 0;
        }
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    ReconciliationService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * REPEATABLE READ makes all four checks see the same moment, so the report describes one
     * state of the ledger. Reading takes no row locks, so payments continue meanwhile.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    Report check() {
        return new Report(clock.instant(), wrongEntries(), wrongBalances(), wrongBalancesAfter(), wrongTotals());
    }

    /** 1. Each entry has line_count lines, and its debits equal its credits. */
    private long wrongEntries() {
        return count("""
                SELECT count(*) FROM (
                    SELECT j.id
                    FROM journal_entries j LEFT JOIN ledger_entries l ON l.journal_entry_id = j.id
                    GROUP BY j.id
                    HAVING count(l.id) <> j.line_count
                        OR sum(CASE l.direction WHEN 'CREDIT' THEN l.amount_cents
                                                ELSE -l.amount_cents END) <> 0
                ) wrong
                """);
    }

    /** 2. Each customer balance equals its credits minus its debits. */
    private long wrongBalances() {
        return count("""
                SELECT count(*) FROM (
                    SELECT a.id
                    FROM accounts a LEFT JOIN ledger_entries l ON l.account_id = a.id
                    WHERE a.kind = 'CUSTOMER'
                    GROUP BY a.id
                    HAVING a.balance_cents <> coalesce(sum(CASE l.direction WHEN 'CREDIT' THEN l.amount_cents
                                                                            ELSE -l.amount_cents END), 0)
                ) wrong
                """);
    }

    /** 3. Each customer line's balance follows from the line before it. The first follows from 0. */
    private long wrongBalancesAfter() {
        return count("""
                SELECT count(*) FROM (
                    SELECT l.balance_after_cents AS actual,
                           lag(l.balance_after_cents, 1, 0::bigint)
                               OVER (PARTITION BY l.account_id ORDER BY l.id)
                           + CASE l.direction WHEN 'CREDIT' THEN l.amount_cents
                                              ELSE -l.amount_cents END AS expected
                    FROM ledger_entries l JOIN accounts a ON a.id = l.account_id
                    WHERE a.kind = 'CUSTOMER'
                ) lines
                WHERE actual IS DISTINCT FROM expected
                """);
    }

    /** 4. All debits equal all credits. This is one comparison, so the count is 0 or 1. */
    private long wrongTotals() {
        return count("""
                SELECT count(*) FROM (
                    SELECT 1 FROM ledger_entries
                    HAVING sum(CASE direction WHEN 'CREDIT' THEN amount_cents
                                              ELSE -amount_cents END) <> 0
                ) wrong
                """);
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
