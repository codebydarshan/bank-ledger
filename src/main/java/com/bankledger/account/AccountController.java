package com.bankledger.account;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.CurrentUser;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.Role;

import io.swagger.v3.oas.annotations.Operation;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts")
class AccountController {

    private static final int MAX_REASON_LENGTH = 140;

    record FreezeRequest(String reason) {
    }

    /** What the caller may send. The owner and balance are never taken from the request. */
    record OpenAccountRequest(AccountType type) {
    }

    record AccountResponse(UUID id, String accountNumber, AccountType type, String currency,
            Account.Status status, long balanceCents, Instant createdAt) {

        static AccountResponse from(Account account) {
            return new AccountResponse(account.id(), account.accountNumber(), account.type(),
                    account.currency(), account.status(), account.balanceCents(), account.createdAt());
        }
    }

    private final AccountService service;
    private final AccountReading reading;
    private final AccountFreezing freezing;
    private final CurrentUser currentUser;

    AccountController(AccountService service, AccountReading reading, AccountFreezing freezing,
            CurrentUser currentUser) {
        this.service = service;
        this.reading = reading;
        this.freezing = freezing;
        this.currentUser = currentUser;
    }

    @Operation(summary = "Open an account. Role: CUSTOMER")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<AccountResponse> open(@RequestBody OpenAccountRequest request) {
        String owner = currentUser.requireRole(Role.CUSTOMER);
        if (request.type() == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "type must be CHEQUING or SAVINGS.");
        }
        Account account = service.open(owner, request.type());
        return ResponseEntity.created(URI.create("/api/v1/accounts/" + account.id()))
                .body(AccountResponse.from(account));
    }

    @Operation(summary = "List your accounts. Role: CUSTOMER")
    @GetMapping
    List<AccountResponse> list() {
        return service.listOwnedBy(currentUser.requireRole(Role.CUSTOMER)).stream().map(AccountResponse::from).toList();
    }

    @Operation(summary = "Show an account. Role: CUSTOMER (own) or ADMIN")
    @GetMapping("/{id}")
    AccountResponse get(@PathVariable UUID id) {
        return AccountResponse.from(reading.get(currentUser.requireCustomerOrAdmin(), id));
    }

    @Operation(summary = "Stop an account from moving money. Role: ADMIN")
    @PostMapping("/{id}/freeze")
    AccountResponse freeze(@PathVariable UUID id, @RequestBody FreezeRequest request) {
        String admin = currentUser.requireRole(Role.ADMIN);
        return AccountResponse.from(freezing.freeze(admin, id, validReason(request.reason())));
    }

    @Operation(summary = "Allow a frozen account to move money again. Role: ADMIN")
    @PostMapping("/{id}/unfreeze")
    AccountResponse unfreeze(@PathVariable UUID id, @RequestBody FreezeRequest request) {
        String admin = currentUser.requireRole(Role.ADMIN);
        return AccountResponse.from(freezing.unfreeze(admin, id, validReason(request.reason())));
    }

    private static String validReason(String reason) {
        // PostgreSQL cannot store the character 0 in text.
        if (reason == null || reason.isBlank() || reason.codePointCount(0, reason.length()) > MAX_REASON_LENGTH
                || reason.indexOf('\0') >= 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "reason must be 1 to " + MAX_REASON_LENGTH + " normal characters.");
        }
        return reason;
    }
}
