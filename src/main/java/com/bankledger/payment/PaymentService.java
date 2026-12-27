package com.bankledger.payment;

import java.util.UUID;

import com.bankledger.account.AccountDirectory;
import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;
import com.bankledger.posting.Money;
import com.bankledger.posting.Movement;
import com.bankledger.posting.PostingService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Each method is one database transaction: everything is saved, or nothing is. */
@Service
@Transactional
class PaymentService {

    private final AccountDirectory accounts;
    private final PostingService posting;

    PaymentService(AccountDirectory accounts, PostingService posting) {
        this.accounts = accounts;
        this.posting = posting;
    }

    Movement deposit(String teller, String accountNumber, Money amount, String description) {
        return posting.deposit(accountServedBy(teller, accountNumber), amount, description, teller);
    }

    Movement withdraw(String teller, String accountNumber, Money amount, String description) {
        return posting.withdraw(accountServedBy(teller, accountNumber), amount, description, teller);
    }

    private UUID accountServedBy(String teller, String accountNumber) {
        var account = accounts.findCustomerAccount(accountNumber)
                .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_NOT_FOUND,
                        "There is no account with this number."));
        if (account.ownerSubject().equals(teller)) {
            throw new ApiException(ErrorCode.SELF_DEALING, "Tellers may not serve their own accounts.");
        }
        return account.id();
    }
}
