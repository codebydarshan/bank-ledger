package com.bankledger.payment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.CurrentUser;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.Role;
import com.bankledger.posting.LedgerLine;
import com.bankledger.posting.Movement;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** It is here and not in the account module, because only this module may use both accounts and postings. */
@RestController
class HistoryController {

    private static final int MAX_LIMIT = 100;

    record EntryResponse(long id, UUID movementId, Movement.Type movementType,
            LedgerLine.Direction direction, long amountCents, long balanceAfterCents,
            String description, Instant createdAt) {

        static EntryResponse from(LedgerLine line) {
            return new EntryResponse(line.id(), line.movementId(), line.movementType(), line.direction(),
                    line.amount().cents(), line.balanceAfter().cents(), line.description(), line.createdAt());
        }
    }

    private final PaymentService service;
    private final CurrentUser currentUser;

    HistoryController(PaymentService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    /** For older lines, send the ID of the last line you received as "before". */
    @GetMapping("/api/v1/accounts/{id}/entries")
    List<EntryResponse> entries(@PathVariable UUID id, @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "" + Long.MAX_VALUE) long before) {
        String customer = currentUser.requireRole(Role.CUSTOMER);
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "limit must be from 1 to " + MAX_LIMIT + ".");
        }
        if (before < 1) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "before must be the ID of an entry.");
        }
        return service.history(customer, id, before, limit).stream().map(EntryResponse::from).toList();
    }
}
