package com.bankledger.account;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
class AccountService {

    private static final int MAX_ATTEMPTS = 5;

    private final AccountRepository accounts;
    private final AccountNumberGenerator numbers;
    private final Clock clock;

    AccountService(AccountRepository accounts, AccountNumberGenerator numbers, Clock clock) {
        this.accounts = accounts;
        this.numbers = numbers;
        this.clock = clock;
    }

    /**
     * Saves first and lets the database refuse a number that is taken, then tries another.
     * Each attempt is its own transaction, because PostgreSQL ends a transaction on an error.
     */
    Account open(String ownerSubject, AccountType type) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return accounts.saveAndFlush(
                        new Account(numbers.generate(), ownerSubject, type, clock.instant()));
            } catch (DataIntegrityViolationException e) {
                if (!isNumberTaken(e)) {
                    throw e;
                }
            }
        }
        throw new IllegalStateException("No free account number after " + MAX_ATTEMPTS + " attempts");
    }

    List<Account> listOwnedBy(String ownerSubject) {
        return accounts.findByOwnerSubjectOrderByCreatedAtAscIdAsc(ownerSubject);
    }

    /** Gives the same answer for a missing account and for someone else's. */
    Account getOwnedBy(String ownerSubject, UUID id) {
        return accounts.findByIdAndOwnerSubject(id, ownerSubject)
                .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_NOT_FOUND,
                        "You have no account with this ID."));
    }

    private static boolean isNumberTaken(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException cause
                && "accounts_number_unique".equals(cause.getConstraintName());
    }
}
