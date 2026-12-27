package com.bankledger.posting;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Reads the ledger lines of one account. The caller must check who owns the account. */
@Service
public class LedgerHistory {

    private final JdbcClient jdbc;

    LedgerHistory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Newest first, starting just below the line "before". Use Long.MAX_VALUE for the newest lines. */
    public List<LedgerLine> linesBefore(UUID accountId, long before, int limit) {
        return jdbc.sql("""
                SELECT l.id, l.journal_entry_id, j.type, l.direction, l.amount_cents,
                       l.balance_after_cents, j.description, l.created_at
                FROM ledger_entries l JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE l.account_id = :account AND l.id < :before
                ORDER BY l.id DESC
                LIMIT :limit
                """)
                .param("account", accountId)
                .param("before", before)
                .param("limit", limit)
                .query((row, number) -> new LedgerLine(
                        row.getLong("id"),
                        row.getObject("journal_entry_id", UUID.class),
                        Movement.Type.valueOf(row.getString("type")),
                        LedgerLine.Direction.valueOf(row.getString("direction")),
                        new Money(row.getLong("amount_cents")),
                        new Money(row.getLong("balance_after_cents")),
                        row.getString("description"),
                        row.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
    }
}
