package com.bankledger.payment;

import java.util.List;
import java.util.UUID;

import com.bankledger.account.AccountDirectory;
import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;
import com.bankledger.posting.LedgerHistory;
import com.bankledger.posting.LedgerLine;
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
    private final LedgerHistory history;

    PaymentService(AccountDirectory accounts, PostingService posting, LedgerHistory history) {
        this.accounts = accounts;
        this.posting = posting;
        this.history = history;
    }

    Movement deposit(String teller, String accountNumber, Money amount, String description) {
        return posting.deposit(accountServedBy(teller, accountNumber), amount, description, teller);
    }

    Movement withdraw(String teller, String accountNumber, Money amount, String description) {
        return posting.withdraw(accountServedBy(teller, accountNumber), amount, description, teller);
    }

    Movement transfer(String customer, UUID sourceId, String destinationNumber, Money amount,
            String description) {
        requireOwner(customer, sourceId);
        UUID destinationId = accounts.findCustomerAccount(destinationNumber)
                .orElseThrow(PostingService::destinationUnavailable).id();
        if (destinationId.equals(sourceId)) {
            throw new ApiException(ErrorCode.SAME_ACCOUNT, "Choose a different destination account.");
        }
        return posting.transfer(sourceId, destinationId, amount, description, customer);
    }

    @Transactional(readOnly = true)
    Movement getTransfer(String customer, UUID transferId) {
        return posting.findTransferOf(customer, transferId)
                .orElseThrow(() -> new ApiException(ErrorCode.TRANSFER_NOT_FOUND,
                        "You have no transfer with this ID."));
    }

    @Transactional(readOnly = true)
    List<LedgerLine> history(String customer, UUID accountId, long before, int limit) {
        requireOwner(customer, accountId);
        return history.linesBefore(accountId, before, limit);
    }

    /** Gives the same answer for a missing account and for someone else's. */
    private void requireOwner(String customer, UUID accountId) {
        if (!accounts.isOwnedBy(accountId, customer)) {
            throw new ApiException(ErrorCode.ACCOUNT_NOT_FOUND, "You have no account with this ID.");
        }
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
