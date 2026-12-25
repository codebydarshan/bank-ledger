package com.bankledger.account;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/**
 * One row of the accounts table. JPA only adds and reads accounts; Immutable stops it from
 * ever updating one, so it can never overwrite a balance with an old value.
 */
@Entity
@Immutable
@Table(name = "accounts")
class Account {

    enum Kind { CUSTOMER, SYSTEM }

    enum Status { ACTIVE, FROZEN }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String accountNumber;
    @Enumerated(EnumType.STRING)
    private Kind kind;
    private String ownerSubject;
    @Enumerated(EnumType.STRING)
    private AccountType type;
    private String currency;
    @Enumerated(EnumType.STRING)
    private Status status;
    private Long balanceCents;
    private Instant createdAt;

    protected Account() {
        // Needed by JPA.
    }

    /** A new, empty customer account. */
    Account(String accountNumber, String ownerSubject, AccountType type, Instant createdAt) {
        this.accountNumber = accountNumber;
        this.kind = Kind.CUSTOMER;
        this.ownerSubject = ownerSubject;
        this.type = type;
        this.currency = "CAD";
        this.status = Status.ACTIVE;
        this.balanceCents = 0L;
        this.createdAt = createdAt;
    }

    UUID id() {
        return id;
    }

    String accountNumber() {
        return accountNumber;
    }

    AccountType type() {
        return type;
    }

    String currency() {
        return currency;
    }

    Status status() {
        return status;
    }

    Long balanceCents() {
        return balanceCents;
    }

    Instant createdAt() {
        return createdAt;
    }
}
