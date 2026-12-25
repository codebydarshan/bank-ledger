package com.bankledger.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Offers only what we need. Extending JpaRepository would also offer delete. */
interface AccountRepository extends Repository<Account, UUID> {

    Account saveAndFlush(Account account);

    List<Account> findByOwnerSubjectOrderByCreatedAtAscIdAsc(String ownerSubject);

    /** Always asks for the owner too, so nobody can read an account by guessing its ID. */
    Optional<Account> findByIdAndOwnerSubject(UUID id, String ownerSubject);
}
