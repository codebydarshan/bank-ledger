package com.bankledger.account;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.CurrentUser;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.Role;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts")
class AccountController {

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
    private final CurrentUser currentUser;

    AccountController(AccountService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @PostMapping
    ResponseEntity<AccountResponse> open(@RequestBody OpenAccountRequest request) {
        String owner = currentUser.requireRole(Role.CUSTOMER);
        if (request.type() == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "type must be CHEQUING or SAVINGS.");
        }
        Account account = service.open(owner, request.type());
        return ResponseEntity.created(URI.create("/api/v1/accounts/" + account.id()))
                .body(AccountResponse.from(account));
    }

    @GetMapping
    List<AccountResponse> list() {
        return service.listOwnedBy(currentUser.requireRole(Role.CUSTOMER)).stream().map(AccountResponse::from).toList();
    }

    @GetMapping("/{id}")
    AccountResponse get(@PathVariable UUID id) {
        return AccountResponse.from(service.getOwnedBy(currentUser.requireRole(Role.CUSTOMER), id));
    }
}
