package com.bankledger.account;

import java.util.UUID;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.Viewer;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AccountReading {

    private final AccountAccess access;
    private final AccountRepository accounts;

    AccountReading(AccountAccess access, AccountRepository accounts) {
        this.access = access;
        this.accounts = accounts;
    }

    /** A refusal still commits, so the record of the attempt is kept. */
    @Transactional(noRollbackFor = ApiException.class)
    public Account get(Viewer viewer, UUID accountId) {
        access.require(viewer, accountId);
        return accounts.findByIdAndKind(accountId, Account.Kind.CUSTOMER).orElseThrow(AccountAccess::notFound);
    }
}
