package com.bankledger.payment;

import java.time.Instant;
import java.util.UUID;

import com.bankledger.posting.Movement;

/** What a caller sees of a payment. It is also stored as JSON, to answer repeated requests. */
record MovementResponse(UUID id, Movement.Type type, long amountCents, String currency,
        String description, Instant createdAt) {

    static MovementResponse from(Movement movement) {
        return new MovementResponse(movement.id(), movement.type(), movement.amount().cents(),
                "CAD", movement.description(), movement.createdAt());
    }
}
