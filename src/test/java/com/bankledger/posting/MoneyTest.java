package com.bankledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void addsAndSubtracts() {
        assertThat(new Money(100).plus(new Money(40))).isEqualTo(new Money(140));
        assertThat(new Money(100).minus(new Money(100))).isEqualTo(new Money(0));
    }

    @Test
    void cannotGoBelowZero() {
        assertThatThrownBy(() -> new Money(100).minus(new Money(101)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void overflowIsAnErrorInsteadOfAWrongNumber() {
        assertThatThrownBy(() -> new Money(Long.MAX_VALUE).plus(new Money(1)))
                .isInstanceOf(ArithmeticException.class);
    }
}
