package com.bankledger.account;

import java.security.SecureRandom;

import org.springframework.stereotype.Component;

/** Creates 12-digit account numbers: 11 random digits, then a Luhn check digit. */
@Component
class AccountNumberGenerator {

    private static final long SMALLEST = 10_000_000_000L;
    private static final long LIMIT = 100_000_000_000L;

    private final SecureRandom random = new SecureRandom();

    String generate() {
        // Never starts with 0, so it can never be the settlement account's number.
        String digits = Long.toString(random.nextLong(SMALLEST, LIMIT));
        return digits + checkDigit(digits);
    }

    /**
     * Luhn: starting from the right, double every second digit and add everything up.
     * The check digit brings the total to a multiple of 10.
     */
    static int checkDigit(String digits) {
        int sum = 0;
        boolean doubleIt = true;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return (10 - sum % 10) % 10;
    }
}
