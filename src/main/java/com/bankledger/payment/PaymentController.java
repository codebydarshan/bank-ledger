package com.bankledger.payment;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.CurrentUser;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.Role;
import com.bankledger.posting.Money;
import com.bankledger.posting.Movement;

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
@RequestMapping("/api/v1")
class PaymentController {

    private static final long MAX_AMOUNT_CENTS = 100_000_000;
    private static final int MAX_DESCRIPTION_LENGTH = 140;

    record CashRequest(String accountNumber, Long amountCents, String description) {
    }

    record TransferRequest(UUID sourceAccountId, String destinationAccountNumber, Long amountCents,
            String description) {
    }

    record MovementResponse(UUID id, Movement.Type type, long amountCents, String currency,
            String description, Instant createdAt) {

        static MovementResponse from(Movement movement) {
            return new MovementResponse(movement.id(), movement.type(), movement.amount().cents(),
                    "CAD", movement.description(), movement.createdAt());
        }
    }

    private final PaymentService service;
    private final CurrentUser currentUser;

    PaymentController(PaymentService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @PostMapping("/deposits")
    @ResponseStatus(HttpStatus.CREATED)
    MovementResponse deposit(@RequestBody CashRequest request) {
        String teller = currentUser.requireRole(Role.TELLER);
        return MovementResponse.from(service.deposit(teller, validNumber("accountNumber", request.accountNumber()),
                validAmount(request.amountCents()), validDescription(request.description())));
    }

    @PostMapping("/withdrawals")
    @ResponseStatus(HttpStatus.CREATED)
    MovementResponse withdraw(@RequestBody CashRequest request) {
        String teller = currentUser.requireRole(Role.TELLER);
        return MovementResponse.from(service.withdraw(teller, validNumber("accountNumber", request.accountNumber()),
                validAmount(request.amountCents()), validDescription(request.description())));
    }

    @PostMapping("/transfers")
    ResponseEntity<MovementResponse> transfer(@RequestBody TransferRequest request) {
        String customer = currentUser.requireRole(Role.CUSTOMER);
        if (request.sourceAccountId() == null) {
            throw invalid("sourceAccountId is required.");
        }
        Movement movement = service.transfer(customer, request.sourceAccountId(),
                validNumber("destinationAccountNumber", request.destinationAccountNumber()),
                validAmount(request.amountCents()), validDescription(request.description()));
        return ResponseEntity.created(URI.create("/api/v1/transfers/" + movement.id()))
                .body(MovementResponse.from(movement));
    }

    @GetMapping("/transfers/{id}")
    MovementResponse getTransfer(@PathVariable UUID id) {
        return MovementResponse.from(service.getTransfer(currentUser.requireRole(Role.CUSTOMER), id));
    }

    private static String validNumber(String field, String accountNumber) {
        if (accountNumber == null || !accountNumber.matches("[0-9]{12}")) {
            throw invalid(field + " must be 12 digits.");
        }
        return accountNumber;
    }

    private static Money validAmount(Long cents) {
        if (cents == null || cents < 1 || cents > MAX_AMOUNT_CENTS) {
            throw invalid("amountCents must be a whole number from 1 to " + MAX_AMOUNT_CENTS + ".");
        }
        return new Money(cents);
    }

    private static String validDescription(String description) {
        if (description == null) {
            return null;
        }
        // PostgreSQL cannot store the character 0 in text.
        if (description.codePointCount(0, description.length()) > MAX_DESCRIPTION_LENGTH
                || description.indexOf('\0') >= 0) {
            throw invalid("description must be at most " + MAX_DESCRIPTION_LENGTH + " normal characters.");
        }
        return description;
    }

    private static ApiException invalid(String detail) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, detail);
    }
}
