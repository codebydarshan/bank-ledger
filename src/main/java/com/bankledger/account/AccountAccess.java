package com.bankledger.account;

import java.util.UUID;

import com.bankledger.audit.AuditLog;
import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;
import com.bankledger.platform.Role;
import com.bankledger.platform.Viewer;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one place that decides who may use an account. Trying someone else's account is recorded,
 * but the answer is the same as for a missing one. The refusal must not cancel the transaction,
 * because that would also remove the record.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiException.class)
public class AccountAccess {

    private record Row(String kind, String ownerSubject) {
    }

    private final JdbcClient jdbc;
    private final AuditLog audit;

    AccountAccess(JdbcClient jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public void require(Viewer viewer, UUID accountId) {
        Row account = jdbc.sql("SELECT kind, owner_subject FROM accounts WHERE id = ?")
                .param(accountId).query(Row.class).optional().orElseThrow(AccountAccess::notFound);
        if (viewer.admin()) {
            // The settlement account has no owner, status or stored balance to show.
            if (account.kind().equals("CUSTOMER")) {
                return;
            }
            throw notFound();
        }
        if (!viewer.subject().equals(account.ownerSubject())) {
            audit.rejected(viewer.subject(), Role.CUSTOMER, AuditLog.Action.ACCESS_DENIED,
                    AuditLog.Target.ACCOUNT, accountId, ErrorCode.ACCOUNT_NOT_FOUND);
            throw notFound();
        }
    }

    static ApiException notFound() {
        return new ApiException(ErrorCode.ACCOUNT_NOT_FOUND, "You have no account with this ID.");
    }
}
