package com.bankledger.posting;

import java.time.Instant;
import java.util.UUID;

/** One line of a customer's account history. */
public record LedgerLine(long id, UUID movementId, Movement.Type movementType, Direction direction,
        Money amount, Money balanceAfter, String description, Instant createdAt) {

    public enum Direction {
        DEBIT, CREDIT
    }
}
