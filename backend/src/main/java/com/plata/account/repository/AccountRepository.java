package com.plata.account.repository;

import com.plata.account.entity.Account;
import com.plata.account.enums.AccountType;
import com.plata.common.money.Currency;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface AccountRepository extends JpaRepository<Account, UUID> {

    List<Account> findAllByOwnerId(UUID ownerId);

    /** The platform's own account for a currency, the counterparty for deposits and withdrawals. */
    Optional<Account> findByTypeAndCurrency(AccountType type, Currency currency);

    /**
     * Loads an account and holds a row lock on it until the transaction ends.
     *
     * <p>Required for every money movement, and the reason is the move to a derived balance. With
     * a stored balance, {@code @Version} was enough: two concurrent withdrawals both wrote the
     * column and the second lost the version check. A derived balance is never written, so there
     * is no column to collide on — two withdrawals could each read a sufficient balance, each
     * append entries, and both commit, leaving the account overdrawn with a perfectly balanced
     * ledger.
     *
     * <p>Locking the account row makes the read-check-append sequence serial per account.
     * {@code @Version} is kept for the lifecycle operations, which do still write the row.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);
}
