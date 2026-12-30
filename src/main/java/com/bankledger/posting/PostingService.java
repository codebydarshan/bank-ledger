package com.bankledger.posting;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only code that changes a balance. MANDATORY means it refuses to run outside a
 * transaction, so the ledger lines and the balance are always saved together.
 *
 * <p>Every refusal happens before anything is written. It must not cancel the transaction, because
 * the caller still has to save that the request was refused.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiException.class)
public class PostingService {

    /** The bank's own account, created by migration V2. */
    private static final UUID SETTLEMENT = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private record CustomerRow(UUID id, String status, long balanceCents) {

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
        Money balanceAfter = activeBalance(lock(Set.of(accountId)).get(accountId)).plus(amount);

        Movement movement = saveEntry(Movement.Type.DEPOSIT, amount, description, createdBy);
        saveLine(movement, SETTLEMENT, "DEBIT", null);
        saveLine(movement, accountId, "CREDIT", balanceAfter);
        saveBalance(accountId, balanceAfter);
        return movement;
    }

    /** Cash out: DEBIT the customer, CREDIT settlement. */
    public Movement withdraw(UUID accountId, Money amount, String description, String createdBy) {
        Money balanceAfter = take(amount, activeBalance(lock(Set.of(accountId)).get(accountId)));

        Movement movement = saveEntry(Movement.Type.WITHDRAWAL, amount, description, createdBy);
        saveLine(movement, accountId, "DEBIT", balanceAfter);
        saveLine(movement, SETTLEMENT, "CREDIT", null);
        saveBalance(accountId, balanceAfter);
        return movement;
    }

    /** Between customers: DEBIT the source, CREDIT the destination. */
    public Movement transfer(UUID sourceId, UUID destinationId, Money amount, String description,
            String createdBy) {
        Map<UUID, CustomerRow> locked = lock(Set.of(sourceId, destinationId));

        // The destination is checked first. Otherwise a sender without enough money would get
        // a different error for a frozen account than for a missing one.
        CustomerRow destination = locked.get(destinationId);
        if (!destination.isActive()) {
            throw destinationUnavailable();
        }
        Money sourceAfter = take(amount, activeBalance(locked.get(sourceId)));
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

    /** Does not check who is asking. */
    public Optional<Movement> findTransfer(UUID transferId) {
        return jdbc.sql("""
                SELECT j.id, j.type, l.amount_cents, j.description, j.created_at
                FROM journal_entries j JOIN ledger_entries l ON l.journal_entry_id = j.id
                WHERE j.id = ? AND j.type = 'TRANSFER' AND l.direction = 'DEBIT'
                """).param(transferId).query(MovementRow.class).optional().map(MovementRow::toMovement);
    }

    /** Whether this user sent or received the money. */
    public boolean tookPart(String subject, UUID movementId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM ledger_entries l JOIN accounts a ON a.id = l.account_id
                               WHERE l.journal_entry_id = ? AND a.owner_subject = ?)
                """).params(movementId, subject).query(Boolean.class).single();
    }

    private static Money take(Money amount, Money balance) {
        if (balance.isLessThan(amount)) {
            throw new ApiException(ErrorCode.INSUFFICIENT_FUNDS, "The account does not hold enough money.");
        }
        return balance.minus(amount);
    }

    private static Money activeBalance(CustomerRow row) {
        if (!row.isActive()) {
            throw new ApiException(ErrorCode.ACCOUNT_FROZEN, "The account is frozen.");
        }
        return new Money(row.balanceCents());
    }

    /**
     * Locks the accounts until the transaction ends, then reads them, so no other request can
     * change a balance in between. ORDER BY makes every request lock in the same order, so two
     * opposite transfers cannot block each other.
     */
    private Map<UUID, CustomerRow> lock(Set<UUID> accountIds) {
        Map<UUID, CustomerRow> rows = jdbc.sql("""
                SELECT id, status, balance_cents FROM accounts
                WHERE id IN (:ids) AND kind = 'CUSTOMER'
                ORDER BY id
                FOR NO KEY UPDATE
                """).param("ids", accountIds).query(CustomerRow.class).stream()
                .collect(Collectors.toMap(CustomerRow::id, Function.identity()));
        if (rows.size() != accountIds.size()) {
            throw new IllegalStateException("An account to lock does not exist");
        }
        return rows;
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
