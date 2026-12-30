package com.bankledger.account;

import java.util.UUID;

import com.bankledger.audit.AuditLog;
import com.bankledger.platform.Role;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stops an account from sending and receiving money, or allows it again. Plain SQL that changes
 * only the status, so it can never overwrite a balance.
 */
@Service
@Transactional
class AccountFreezing {

    private final JdbcClient jdbc;
    private final AccountRepository accounts;
    private final AuditLog audit;

    AccountFreezing(JdbcClient jdbc, AccountRepository accounts, AuditLog audit) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.audit = audit;
    }

    Account freeze(String admin, UUID accountId, String reason) {
        return change(admin, accountId, Account.Status.FROZEN, AuditLog.Action.ACCOUNT_FROZEN, reason);
    }

    Account unfreeze(String admin, UUID accountId, String reason) {
        return change(admin, accountId, Account.Status.ACTIVE, AuditLog.Action.ACCOUNT_UNFROZEN, reason);
    }

    /**
     * The UPDATE waits for a payment that is using the account, and the next payment then sees the
     * new status. If the account already has this status, nothing changes and nothing is recorded.
     */
    private Account change(String admin, UUID accountId, Account.Status status, AuditLog.Action action,
            String reason) {
        int changed = jdbc.sql("""
                UPDATE accounts SET status = :status
                WHERE id = :id AND kind = 'CUSTOMER' AND status <> :status
                """).param("status", status.name()).param("id", accountId).update();
        if (changed == 1) {
            audit.success(admin, Role.ADMIN, action, AuditLog.Target.ACCOUNT, accountId, reason);
        }
        return accounts.findByIdAndKind(accountId, Account.Kind.CUSTOMER).orElseThrow(AccountAccess::notFound);
    }
}
