package com.bankledger.payment;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import com.bankledger.account.AccountAccess;
import com.bankledger.account.AccountDirectory;
import com.bankledger.audit.AuditLog;
import com.bankledger.audit.AuditLog.Action;
import com.bankledger.audit.AuditLog.Target;
import com.bankledger.idempotency.IdempotencyKeys;
import com.bankledger.idempotency.IdempotencyKeys.SavedReply;
import com.bankledger.idempotency.IdempotentRequest;
import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.Role;
import com.bankledger.platform.Viewer;
import com.bankledger.posting.LedgerHistory;
import com.bankledger.posting.LedgerLine;
import com.bankledger.posting.Money;
import com.bankledger.posting.Movement;
import com.bankledger.posting.PostingService;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

/** Each method is one database transaction: everything is saved, or nothing is. */
@Service
@Transactional
class PaymentService {

    /** How each kind of payment appears in the audit log. */
    private enum Operation {
        DEPOSIT(Role.TELLER, Action.DEPOSIT_POSTED, Action.DEPOSIT_REJECTED),
        WITHDRAWAL(Role.TELLER, Action.WITHDRAWAL_POSTED, Action.WITHDRAWAL_REJECTED),
        TRANSFER(Role.CUSTOMER, Action.TRANSFER_POSTED, Action.TRANSFER_REJECTED);

        private final Role role;
        private final Action posted;
        private final Action rejected;

        Operation(Role role, Action posted, Action rejected) {
            this.role = role;
            this.posted = posted;
            this.rejected = rejected;
        }
    }

    private record SavedRefusal(ErrorCode code, String detail) {
    }

    private final AccountDirectory accounts;
    private final AccountAccess access;
    private final PostingService posting;
    private final LedgerHistory history;
    private final IdempotencyKeys keys;
    private final AuditLog audit;
    private final JsonMapper json;

    PaymentService(AccountDirectory accounts, AccountAccess access, PostingService posting,
            LedgerHistory history, IdempotencyKeys keys, AuditLog audit, JsonMapper json) {
        this.accounts = accounts;
        this.access = access;
        this.posting = posting;
        this.history = history;
        this.keys = keys;
        this.audit = audit;
        this.json = json;
    }

    PaymentReply deposit(IdempotentRequest request, String accountNumber, Money amount, String description) {
        String teller = request.subject();
        UUID accountId = accountServedBy(teller, accountNumber);
        return once(Operation.DEPOSIT, request, accountId, () -> posting.deposit(accountId, amount, description, teller));
    }

    PaymentReply withdraw(IdempotentRequest request, String accountNumber, Money amount, String description) {
        String teller = request.subject();
        UUID accountId = accountServedBy(teller, accountNumber);
        return once(Operation.WITHDRAWAL, request, accountId, () -> posting.withdraw(accountId, amount, description, teller));
    }

    PaymentReply transfer(IdempotentRequest request, UUID sourceId, String destinationNumber, Money amount,
            String description) {
        try {
            access.require(new Viewer(request.subject(), false), sourceId);
        } catch (ApiException e) {
            // Returned, so the record of the attempt is saved. The key is not used up.
            return new PaymentReply(null, e, false);
        }
        return once(Operation.TRANSFER, request, sourceId,
                () -> transferTo(destinationNumber, sourceId, amount, description, request.subject()));
    }

    /**
     * Runs the payment only if its key is new, and saves the reply and an audit record with it. A
     * refusal is saved too: a late copy of a refused request must not suddenly succeed.
     */
    private PaymentReply once(Operation operation, IdempotentRequest request, UUID accountId,
            Supplier<Movement> payment) {
        var saved = keys.take(request);
        if (saved.isPresent()) {
            return replay(saved.get());
        }
        try {
            var movement = MovementResponse.from(payment.get());
            keys.saveReply(request, HttpStatus.CREATED.value(), json.writeValueAsString(movement), movement.id());
            audit.success(request.subject(), operation.role, operation.posted, Target.MOVEMENT, movement.id());
            return new PaymentReply(movement, null, false);
        } catch (ApiException e) {
            keys.saveReply(request, e.code().status().value(),
                    json.writeValueAsString(new SavedRefusal(e.code(), e.getMessage())), null);
            audit.rejected(request.subject(), operation.role, operation.rejected, Target.ACCOUNT, accountId,
                    e.code());
            return new PaymentReply(null, e, false);
        }
    }

    private PaymentReply replay(SavedReply saved) {
        if (saved.status() == HttpStatus.CREATED.value()) {
            return new PaymentReply(json.readValue(saved.body(), MovementResponse.class), null, true);
        }
        var refusal = json.readValue(saved.body(), SavedRefusal.class);
        return new PaymentReply(null, new ApiException(refusal.code(), refusal.detail()), true);
    }

    private Movement transferTo(String destinationNumber, UUID sourceId, Money amount, String description,
            String customer) {
        UUID destinationId = accounts.findCustomerAccount(destinationNumber)
                .orElseThrow(PostingService::destinationUnavailable).id();
        if (destinationId.equals(sourceId)) {
            throw new ApiException(ErrorCode.SAME_ACCOUNT, "Choose a different destination account.");
        }
        return posting.transfer(sourceId, destinationId, amount, description, customer);
    }

    /** Trying someone else's transfer is recorded, but looks the same as a missing one. */
    @Transactional(noRollbackFor = ApiException.class)
    Movement getTransfer(Viewer viewer, UUID transferId) {
        Movement transfer = posting.findTransfer(transferId).orElseThrow(PaymentService::transferNotFound);
        if (!viewer.admin() && !posting.tookPart(viewer.subject(), transferId)) {
            audit.rejected(viewer.subject(), Role.CUSTOMER, Action.ACCESS_DENIED, Target.MOVEMENT, transferId,
                    ErrorCode.TRANSFER_NOT_FOUND);
            throw transferNotFound();
        }
        return transfer;
    }

    @Transactional(noRollbackFor = ApiException.class)
    List<LedgerLine> history(Viewer viewer, UUID accountId, long before, int limit) {
        access.require(viewer, accountId);
        return history.linesBefore(accountId, before, limit);
    }

    private static ApiException transferNotFound() {
        return new ApiException(ErrorCode.TRANSFER_NOT_FOUND, "You have no transfer with this ID.");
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
