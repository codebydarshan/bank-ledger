package com.bankledger.posting;

import java.time.Instant;
import java.util.UUID;

/** A saved money movement. */
public record Movement(UUID id, Type type, Money amount, String description, Instant createdAt) {

    public enum Type {
        DEPOSIT, WITHDRAWAL, TRANSFER
    }
}
