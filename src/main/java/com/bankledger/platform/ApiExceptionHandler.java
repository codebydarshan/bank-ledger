package com.bankledger.platform;

import java.net.URI;
import java.sql.SQLTransientConnectionException;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns every error into the same JSON format (RFC 9457), without internal details. */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** Requests we refuse ourselves. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> refused(ApiException e) {
        ErrorCode code = e.code();
        HttpHeaders headers = new HttpHeaders();
        if (code == ErrorCode.BUSY) {
            headers.set(HttpHeaders.RETRY_AFTER, "1");
        }
        if (code == ErrorCode.UNAUTHENTICATED) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return ResponseEntity.status(code.status()).headers(headers)
                .body(problem(code.status(), code.name(), code.title(), e.getMessage()));
    }

    /** Bugs, outages and busy accounts. The cause goes to the log, never to the caller. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> unexpected(Exception e) {
        if (SqlState.LOCK_TIMEOUT.equals(SqlState.of(e))) {
            return refused(new ApiException(ErrorCode.BUSY, "The account is busy. Nothing was changed. Try again."));
        }
        if (noFreeConnection(e)) {
            log.warn("All database connections are busy");
            return refused(new ApiException(ErrorCode.BUSY, "The service is busy. Nothing was changed. Try again."));
        }
        log.error("Request failed", e);
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(status).body(problem(status, status.name(),
                "Something went wrong", "Quote the correlationId when reporting this."));
    }

    /** Requests Spring refuses, such as broken JSON or an unknown address. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        if (status.is5xxServerError()) {
            log.error("Request failed", e);
        }
        ProblemDetail problem = status == HttpStatus.BAD_REQUEST
                ? problem(status, ErrorCode.VALIDATION_FAILED.name(), ErrorCode.VALIDATION_FAILED.title(),
                        "The request is missing something, is not valid JSON, or has an unknown field or wrong value.")
                : problem(status, status.name(), status.getReasonPhrase(), null);
        return super.handleExceptionInternal(e, problem, headers, statusCode, request);
    }

    /** If the pool also names a cause, it could not reach the database. That is a fault, not a rush. */
    private static boolean noFreeConnection(Throwable error) {
        for (Throwable e = error; e != null; e = e.getCause()) {
            if (e instanceof SQLTransientConnectionException) {
                return e.getCause() == null;
            }
        }
        return false;
    }

    private static ProblemDetail problem(HttpStatus status, String code, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setType(URI.create(
                "urn:bankledger:problem:" + code.toLowerCase(Locale.ROOT).replace('_', '-')));
        problem.setTitle(title);
        problem.setDetail(detail != null ? detail : title);
        problem.setProperty("code", code);
        problem.setProperty("correlationId", CorrelationId.current());
        return problem;
    }
}
