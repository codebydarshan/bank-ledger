package com.bankledger.audit;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;

import com.bankledger.platform.CorrelationId;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.Role;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records who did what. MANDATORY means the record is saved in the same transaction as the
 * action, so nothing can happen without being recorded.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class AuditLog {

    public enum Action {
        ACCOUNT_OPENED, ACCOUNT_FROZEN, ACCOUNT_UNFROZEN,
        ACCESS_DENIED,
        DEPOSIT_POSTED, DEPOSIT_REJECTED,
        WITHDRAWAL_POSTED, WITHDRAWAL_REJECTED,
        TRANSFER_POSTED, TRANSFER_REJECTED
    }

    public enum Target {
        ACCOUNT, MOVEMENT
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    AuditLog(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void success(String actor, Role role, Action action, Target target, UUID targetId) {
        save(actor, role, action, target, targetId, "SUCCESS", null, null);
    }

    /** The note is free text written by the actor. */
    public void success(String actor, Role role, Action action, Target target, UUID targetId, String note) {
        save(actor, role, action, target, targetId, "SUCCESS", null, note);
    }

    public void rejected(String actor, Role role, Action action, Target target, UUID targetId, ErrorCode reason) {
        save(actor, role, action, target, targetId, "REJECTED", reason.name(), null);
    }

    private void save(String actor, Role role, Action action, Target target, UUID targetId,
            String outcome, String reason, String note) {
        jdbc.sql("""
                INSERT INTO audit_log (actor_subject, actor_role, action, target_type, target_id,
                                       outcome, reason_code, note, correlation_id, created_at)
                VALUES (:actor, :role, :action, :targetType, :targetId,
                        :outcome, :reason, :note, CAST(:correlationId AS uuid), :createdAt)
                """)
                .param("actor", actor)
                .param("role", role.name())
                .param("action", action.name())
                .param("targetType", target.name())
                .param("targetId", targetId.toString())
                .param("outcome", outcome)
                .param("reason", reason)
                .param("note", note)
                .param("correlationId", CorrelationId.current())
                .param("createdAt", clock.instant().atOffset(ZoneOffset.UTC))
                .update();
    }
}
