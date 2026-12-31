package com.bankledger.payment;

import java.net.URI;
import java.util.UUID;
import java.util.function.Supplier;

import com.bankledger.idempotency.IdempotentRequest;
import com.bankledger.platform.ApiException;
import com.bankledger.platform.CurrentUser;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.Role;
import com.bankledger.posting.Money;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class PaymentController {

    private static final String KEY = "Idempotency-Key";
    private static final String KEY_HELP = "16 to 64 letters, digits or hyphens. Use a new one for each payment, "
            + "and the same one to repeat a payment safely.";
    private static final long MAX_AMOUNT_CENTS = 100_000_000;
    private static final int MAX_DESCRIPTION_LENGTH = 140;

    record CashRequest(String accountNumber, Long amountCents, String description) {
    }

    record TransferRequest(UUID sourceAccountId, String destinationAccountNumber, Long amountCents,
            String description) {
    }

    private final PaymentService service;
    private final DeadlockRetry retry;
    private final CurrentUser currentUser;

    PaymentController(PaymentService service, DeadlockRetry retry, CurrentUser currentUser) {
        this.service = service;
        this.retry = retry;
        this.currentUser = currentUser;
    }

    @Operation(summary = "Put cash into an account. Role: TELLER")
    @PostMapping("/deposits")
    @ResponseStatus(HttpStatus.CREATED)
    MovementResponse deposit(
            @Parameter(required = true, description = KEY_HELP) @RequestHeader(name = KEY, required = false) String key,
            @RequestBody CashRequest request, HttpServletResponse response) {
        String teller = currentUser.requireRole(Role.TELLER);
        String number = validNumber("accountNumber", request.accountNumber());
        Money amount = validAmount(request.amountCents());
        String description = validDescription(request.description());
        var once = IdempotentRequest.of(teller, key, "deposit", number, amount.cents(), description);
        return send(response, () -> service.deposit(once, number, amount, description));
    }

    @Operation(summary = "Take cash out of an account. Role: TELLER")
    @PostMapping("/withdrawals")
    @ResponseStatus(HttpStatus.CREATED)
    MovementResponse withdraw(
            @Parameter(required = true, description = KEY_HELP) @RequestHeader(name = KEY, required = false) String key,
            @RequestBody CashRequest request, HttpServletResponse response) {
        String teller = currentUser.requireRole(Role.TELLER);
        String number = validNumber("accountNumber", request.accountNumber());
        Money amount = validAmount(request.amountCents());
        String description = validDescription(request.description());
        var once = IdempotentRequest.of(teller, key, "withdrawal", number, amount.cents(), description);
        return send(response, () -> service.withdraw(once, number, amount, description));
    }

    @Operation(summary = "Send money from your account. Role: CUSTOMER")
    @PostMapping("/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<MovementResponse> transfer(
            @Parameter(required = true, description = KEY_HELP) @RequestHeader(name = KEY, required = false) String key,
            @RequestBody TransferRequest request, HttpServletResponse response) {
        String customer = currentUser.requireRole(Role.CUSTOMER);
        if (request.sourceAccountId() == null) {
            throw invalid("sourceAccountId is required.");
        }
        String destination = validNumber("destinationAccountNumber", request.destinationAccountNumber());
        Money amount = validAmount(request.amountCents());
        String description = validDescription(request.description());
        UUID source = request.sourceAccountId();
        var once = IdempotentRequest.of(customer, key, "transfer", source, destination, amount.cents(), description);
        MovementResponse movement = send(response,
                () -> service.transfer(once, source, destination, amount, description));
        return ResponseEntity.created(URI.create("/api/v1/transfers/" + movement.id()))
                .body(movement);
    }

    /** Also marks a repeated reply, whether it is a movement or an error. */
    private MovementResponse send(HttpServletResponse response, Supplier<PaymentReply> payment) {
        PaymentReply reply = retry.run(payment);
        if (reply.replayed()) {
            response.setHeader("Idempotent-Replayed", "true");
        }
        return reply.movementOrThrow();
    }

    @Operation(summary = "Show a transfer. Role: CUSTOMER (sender or receiver) or ADMIN")
    @GetMapping("/transfers/{id}")
    MovementResponse getTransfer(@PathVariable UUID id) {
        return MovementResponse.from(service.getTransfer(currentUser.requireCustomerOrAdmin(), id));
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
