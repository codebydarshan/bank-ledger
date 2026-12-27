package com.bankledger.posting;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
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

        boolean isActive() {
            return status.equals("ACTIVE");
        }
    }

    private record MovementRow(UUID id, String type, long amountCents, String description,
            OffsetDateTime createdAt) {

        Movement toMovement() {
            return new Movement(id, Movement.Type.valueOf(type), new Money(amountCents), description,
                    createdAt.toInstant());
        }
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
        Money balanceAfter = take(amount, activeBalance(accountId));

        Movement movement = saveEntry(Movement.Type.WITHDRAWAL, amount, description, createdBy);
        saveLine(movement, accountId, "DEBIT", balanceAfter);
        saveLine(movement, SETTLEMENT, "CREDIT", null);
        saveBalance(accountId, balanceAfter);
        return movement;
    }

    /** Between customers: DEBIT the source, CREDIT the destination. */
    public Movement transfer(UUID sourceId, UUID destinationId, Money amount, String description,
            String createdBy) {
        // The destination is checked first. Otherwise a sender without enough money would get
        // a different error for a frozen account than for a missing one.
        CustomerRow destination = customer(destinationId);
        if (!destination.isActive()) {
            throw destinationUnavailable();
        }
        Money sourceAfter = take(amount, activeBalance(sourceId));
        Money destinationAfter = new Money(destination.balanceCents()).plus(amount);

        Movement movement = saveEntry(Movement.Type.TRANSFER, amount, description, createdBy);
        saveLine(movement, sourceId, "DEBIT", sourceAfter);
        saveLine(movement, destinationId, "CREDIT", destinationAfter);
        saveBalance(sourceId, sourceAfter);
        saveBalance(destinationId, destinationAfter);
        return movement;
    }

    /** One error for a missing and a frozen destination, so the sender cannot learn which. */
    public static ApiException destinationUnavailable() {
        return new ApiException(ErrorCode.DESTINATION_UNAVAILABLE,
                "The destination account cannot receive this transfer.");
    }

    /** Finds a transfer only if this user owns one of its two accounts. */
    public Optional<Movement> findTransferOf(String ownerSubject, UUID transferId) {
        return jdbc.sql("""
                SELECT j.id, j.type, l.amount_cents, j.description, j.created_at
                FROM journal_entries j JOIN ledger_entries l ON l.journal_entry_id = j.id
                WHERE j.id = :id AND j.type = 'TRANSFER' AND l.direction = 'DEBIT'
                  AND EXISTS (SELECT 1 FROM ledger_entries mine JOIN accounts a ON a.id = mine.account_id
                              WHERE mine.journal_entry_id = j.id AND a.owner_subject = :owner)
                """)
                .param("id", transferId)
                .param("owner", ownerSubject)
                .query(MovementRow.class).optional().map(MovementRow::toMovement);
    }

    private static Money take(Money amount, Money balance) {
        if (balance.isLessThan(amount)) {
            throw new ApiException(ErrorCode.INSUFFICIENT_FUNDS, "The account does not hold enough money.");
        }
        return balance.minus(amount);
    }

    private Money activeBalance(UUID accountId) {
        CustomerRow row = customer(accountId);
        if (!row.isActive()) {
            throw new ApiException(ErrorCode.ACCOUNT_FROZEN, "The account is frozen.");
        }
        return new Money(row.balanceCents());
    }

    // NOT SAFE YET: without a lock, two requests can read the same balance and one change is
    // lost. Step 4 shows this with a failing test, then adds the lock.
    private CustomerRow customer(UUID accountId) {
        return jdbc.sql("""
                SELECT status, balance_cents FROM accounts WHERE id = ? AND kind = 'CUSTOMER'
                """).param(accountId).query(CustomerRow.class).single();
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
