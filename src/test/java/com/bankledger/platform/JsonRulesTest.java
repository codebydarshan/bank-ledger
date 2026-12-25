package com.bankledger.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bankledger.DatabaseTest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** The JSON rules for whole numbers, ready for the money requests in step 3. */
class JsonRulesTest extends DatabaseTest {

    record Amount(long amountCents) {
    }

    @Autowired
    private JsonMapper json;

    @Test
    void wholeNumberIsAccepted() {
        assertThat(json.readValue("{\"amountCents\": 40}", Amount.class).amountCents()).isEqualTo(40);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"amountCents\": 40.5}",
            "{\"amountCents\": 40.0}",
            "{\"amountCents\": \"40\"}",
            "{\"amountCents\": 40, \"balanceCents\": 1000}"
    })
    void anythingElseIsRefused(String body) {
        assertThatThrownBy(() -> json.readValue(body, Amount.class)).isInstanceOf(JacksonException.class);
    }
}
