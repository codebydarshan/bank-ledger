package com.bankledger.posting;

/** An amount in whole cents, never negative. Overflow is an error instead of a wrong number. */
public record Money(long cents) {

    public Money {
        if (cents < 0) {
            throw new IllegalArgumentException("Money cannot be negative");
        }
    }

    Money plus(Money other) {
        return new Money(Math.addExact(cents, other.cents));
    }

    Money minus(Money other) {
        return new Money(Math.subtractExact(cents, other.cents));
    }

    boolean isLessThan(Money other) {
        return cents < other.cents;
    }
}
