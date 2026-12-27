package com.bankledger.posting;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only code that changes a balance. MANDATORY means it refuses to run outside a
 * transaction, so the ledger lines and the balance are always saved together.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class PostingService {

    /** The bank's own account, created by migration V2. */
    private static final UUID SETTLEMENT = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private record CustomerRow(String status, long balanceCents) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    PostingService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Cash in: DEBIT settlement, CREDIT the customer. */
    public Movement deposit(UUID accountId, Money amount, String description, String createdBy) {
        Money balanceAfter = activeBalance(accountId).plus(amount);

        Movement movement = saveEntry(Movement.Type.DEPOSIT, amount, description, createdBy);
        saveLine(movement, SETTLEMENT, "DEBIT", null);
        saveLine(movement, accountId, "CREDIT", balanceAfter);
        saveBalance(accountId, balanceAfter);
        return movement;
    }

    /** Cash out: DEBIT the customer, CREDIT settlement. */
    public Movement withdraw(UUID accountId, Money amount, String description, String createdBy) {
        Money balance = activeBalance(accountId);
        if (balance.isLessThan(amount)) {
            throw new ApiException(ErrorCode.INSUFFICIENT_FUNDS, "The account does not hold enough money.");
        }
        Money balanceAfter = balance.minus(amount);

        Movement movement = saveEntry(Movement.Type.WITHDRAWAL, amount, description, createdBy);
        saveLine(movement, accountId, "DEBIT", balanceAfter);
        saveLine(movement, SETTLEMENT, "CREDIT", null);
        saveBalance(accountId, balanceAfter);
        return movement;
    }

    // NOT SAFE YET: without a lock, two requests can read the same balance and one change is
    // lost. Step 4 shows this with a failing test, then adds the lock.
    private Money activeBalance(UUID accountId) {
        CustomerRow row = jdbc.sql("""
                SELECT status, balance_cents FROM accounts WHERE id = ? AND kind = 'CUSTOMER'
                """).param(accountId).query(CustomerRow.class).single();
        if (!row.status().equals("ACTIVE")) {
            throw new ApiException(ErrorCode.ACCOUNT_FROZEN, "The account is frozen.");
        }
        return new Money(row.balanceCents());
    }

    private Movement saveEntry(Movement.Type type, Money amount, String description, String createdBy) {
        Instant now = clock.instant();
        var movement = new Movement(UUID.randomUUID(), type, amount, description, now);
        jdbc.sql("""
                INSERT INTO journal_entries (id, type, line_count, description, created_by, created_at)
                VALUES (:id, :type, 2, :description, :createdBy, :createdAt)
                """)
                .param("id", movement.id())
                .param("type", type.name())
                .param("description", description)
                .param("createdBy", createdBy)
                .param("createdAt", now.atOffset(ZoneOffset.UTC))
                .update();
        return movement;
    }

    private void saveLine(Movement movement, UUID accountId, String direction, Money balanceAfter) {
        jdbc.sql("""
                INSERT INTO ledger_entries
                    (journal_entry_id, account_id, direction, amount_cents, balance_after_cents, created_at)
                VALUES (:entry, :account, :direction, :amount, :balanceAfter, :createdAt)
                """)
                .param("entry", movement.id())
                .param("account", accountId)
                .param("direction", direction)
                .param("amount", movement.amount().cents())
                .param("balanceAfter", balanceAfter == null ? null : balanceAfter.cents())
                .param("createdAt", movement.createdAt().atOffset(ZoneOffset.UTC))
                .update();
    }

    private void saveBalance(UUID accountId, Money balance) {
        jdbc.sql("UPDATE accounts SET balance_cents = ? WHERE id = ?")
                .params(balance.cents(), accountId).update();
    }
}
