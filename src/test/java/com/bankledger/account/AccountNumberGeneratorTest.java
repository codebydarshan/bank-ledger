package com.bankledger.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AccountNumberGeneratorTest {

    private final AccountNumberGenerator generator = new AccountNumberGenerator();

    // Published examples: the standard Luhn example and two well-known test card numbers.
    @ParameterizedTest
    @CsvSource({
            "7992739871, 3",
            "411111111111111, 1",
            "37828224631000, 5",
            "00000000000, 0"
    })
    void checkDigitMatchesKnownExamples(String digits, int expected) {
        assertThat(AccountNumberGenerator.checkDigit(digits)).isEqualTo(expected);
    }

    @RepeatedTest(100)
    void generatedNumberHasTwelveDigitsAndCorrectCheckDigit() {
        String number = generator.generate();

        assertThat(number).matches("[1-9][0-9]{11}");
        assertThat(isValid(number)).isTrue();
    }

    @Test
    void anySingleWrongDigitIsDetected() {
        String number = generator.generate();

        for (int position = 0; position < number.length(); position++) {
            for (char wrong = '0'; wrong <= '9'; wrong++) {
                if (wrong != number.charAt(position)) {
                    var typo = new StringBuilder(number);
                    typo.setCharAt(position, wrong);
                    assertThat(isValid(typo.toString())).as(typo.toString()).isFalse();
                }
            }
        }
    }

    private static boolean isValid(String number) {
        int last = number.length() - 1;
        return AccountNumberGenerator.checkDigit(number.substring(0, last)) == number.charAt(last) - '0';
    }
}
