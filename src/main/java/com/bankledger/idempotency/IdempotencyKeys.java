package com.bankledger.idempotency;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.SqlState;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Remembers each payment request and its reply. MANDATORY means the key is saved in the same
 * transaction as the money, so one can never exist without the other.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class IdempotencyKeys {

    public record SavedReply(int status, String body) {
    }

    private record Row(String requestHash, int responseStatus, String responseBody) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    IdempotencyKeys(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Takes the key for this request, or returns the reply if the request was already handled.
     * If the same request is still running, the INSERT waits until that one commits.
     */
    public Optional<SavedReply> take(IdempotentRequest request) {
        if (insert(request)) {
            return Optional.empty();
        }
        Row row = jdbc.sql("""
                SELECT request_hash, response_status, response_body::text AS response_body
                FROM idempotency_keys WHERE subject = ? AND idempotency_key = ?
                """).params(request.subject(), request.key()).query(Row.class).single();
        if (!row.requestHash().equals(request.hash())) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "This Idempotency-Key was already used for a different request.");
        }
        return Optional.of(new SavedReply(row.responseStatus(), row.responseBody()));
    }

    /** The entry ID is null when the request was refused. */
    public void saveReply(IdempotentRequest request, int status, String body, UUID journalEntryId) {
        jdbc.sql("""
                UPDATE idempotency_keys
                SET response_status = :status, response_body = CAST(:body AS jsonb), journal_entry_id = :entry
                WHERE subject = :subject AND idempotency_key = :key
                """)
                .param("status", status)
                .param("body", body)
                .param("entry", journalEntryId)
                .param("subject", request.subject())
                .param("key", request.key())
                .update();
    }

    private boolean insert(IdempotentRequest request) {
        try {
            return jdbc.sql("""
                    INSERT INTO idempotency_keys (subject, idempotency_key, request_hash, created_at)
                    VALUES (?, ?, ?, ?)
                    ON CONFLICT DO NOTHING
                    """)
                    .params(request.subject(), request.key(), request.hash(),
                            clock.instant().atOffset(ZoneOffset.UTC))
                    .update() == 1;
        } catch (DataAccessException e) {
            if (SqlState.LOCK_TIMEOUT.equals(SqlState.of(e))) {
                throw new ApiException(ErrorCode.REQUEST_IN_PROGRESS,
                        "The same request is still being handled. Try again with the same key.");
            }
            throw e;
        }
    }
}
