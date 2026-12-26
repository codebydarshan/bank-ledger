package com.bankledger.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankledger.DatabaseTest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/** Each test is rolled back at the end, so no accounts are left behind. */
@Transactional
class AccountsTableTest extends DatabaseTest {

    private static final String VALID_CUSTOMER =
            "'400000000001', 'CUSTOMER', 'alice', 'CHEQUING', 'CAD', 'ACTIVE', 0";

    @Autowired
    private JdbcClient jdbc;

    @Test
    void customerAccountIsSaved() {
        insert(VALID_CUSTOMER);

        assertThat(jdbc.sql("SELECT balance_cents FROM accounts WHERE account_number = '400000000001'")
                .query(Long.class).single()).isZero();
    }

    @Test
    void settlementAccountExistsWithoutStoredBalance() {
        assertThat(jdbc.sql("""
                SELECT count(*) FROM accounts
                WHERE id = '00000000-0000-0000-0000-000000000001'
                  AND kind = 'SYSTEM' AND balance_cents IS NULL
                """).query(Long.class).single()).isEqualTo(1);
    }

    // Left: the rule that must refuse the row. Right: the row.
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            accounts_number_format        | '12345', 'CUSTOMER', 'alice', 'CHEQUING', 'CAD', 'ACTIVE', 0
            accounts_number_format        | '40000000000A', 'CUSTOMER', 'alice', 'CHEQUING', 'CAD', 'ACTIVE', 0
            accounts_kind_valid           | '400000000001', 'OTHER', 'alice', 'CHEQUING', 'CAD', 'ACTIVE', 0
            accounts_type_valid           | '400000000001', 'CUSTOMER', 'alice', 'CREDIT', 'CAD', 'ACTIVE', 0
            accounts_currency_valid       | '400000000001', 'CUSTOMER', 'alice', 'CHEQUING', 'USD', 'ACTIVE', 0
            accounts_status_valid         | '400000000001', 'CUSTOMER', 'alice', 'CHEQUING', 'CAD', 'CLOSED', 0
            accounts_balance_not_negative | '400000000001', 'CUSTOMER', 'alice', 'CHEQUING', 'CAD', 'ACTIVE', -1
            accounts_fields_match_kind    | '400000000001', 'CUSTOMER', NULL, 'CHEQUING', 'CAD', 'ACTIVE', 0
            accounts_fields_match_kind    | '400000000001', 'CUSTOMER', 'alice', NULL, 'CAD', 'ACTIVE', 0
            accounts_fields_match_kind    | '400000000001', 'CUSTOMER', 'alice', 'CHEQUING', 'CAD', 'ACTIVE', NULL
            accounts_fields_match_kind    | '400000000001', 'SYSTEM', NULL, NULL, 'CAD', 'ACTIVE', 0
            accounts_single_system        | '400000000001', 'SYSTEM', NULL, NULL, 'CAD', 'ACTIVE', NULL
            """)
    void badRowIsRefused(String rule, String row) {
        assertThat(databaseErrorFrom(() -> insert(row)).getMessage())
                .contains("\"" + rule + "\"");
    }

    @Test
    void newAccountCannotStartWithMoney() {
        assertThat(databaseErrorFrom(() -> insert(
                "'400000000001', 'CUSTOMER', 'alice', 'CHEQUING', 'CAD', 'ACTIVE', 1")).getMessage())
                .contains("must start with a balance of 0");
    }

    @Test
    void accountNumberCannotBeUsedTwice() {
        insert(VALID_CUSTOMER);

        assertThat(databaseErrorFrom(() -> insert(VALID_CUSTOMER)).getMessage())
                .contains("accounts_number_unique");
    }

    @Test
    void serviceMayChangeBalanceAndStatus() {
        insert(VALID_CUSTOMER);

        assertThat(jdbc.sql("""
                UPDATE accounts SET balance_cents = 500, status = 'FROZEN'
                WHERE account_number = '400000000001'
                """).update()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE accounts SET kind = 'SYSTEM'",
            "UPDATE accounts SET owner_subject = 'mallory'",
            "UPDATE accounts SET account_number = '400000000009'",
            "DELETE FROM accounts",
            "TRUNCATE accounts"
    })
    void serviceMayNotChangeAnythingElse(String sql) {
        assertThat(databaseErrorFrom(() -> jdbc.sql(sql).update()).getSQLState())
                .isEqualTo(PERMISSION_DENIED);
    }

    private void insert(String row) {
        jdbc.sql("""
                INSERT INTO accounts
                    (id, account_number, kind, owner_subject, type, currency, status, balance_cents)
                VALUES (gen_random_uuid(), %s)
                """.formatted(row)).update();
    }
}
