package com.bankledger.account;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Lets other modules find an account by its number. Plain SQL, because it runs while money moves. */
@Service
public class AccountDirectory {

    public record Entry(UUID id, String ownerSubject) {
    }

    private final JdbcClient jdbc;

    AccountDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Finds customer accounts only, so the settlement account counts as missing. */
    public Optional<Entry> findCustomerAccount(String accountNumber) {
        return jdbc.sql("""
                SELECT id, owner_subject FROM accounts
                WHERE account_number = ? AND kind = 'CUSTOMER'
                """).param(accountNumber).query(Entry.class).optional();
    }

    public boolean isOwnedBy(UUID accountId, String ownerSubject) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM accounts WHERE id = ? AND owner_subject = ?)")
                .params(accountId, ownerSubject).query(Boolean.class).single();
    }
}
