package com.plata.ledger.repository;

import com.plata.ledger.entity.LedgerEntry;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    /**
     * The account's balance: the sum of its entries, signed by direction.
     *
     * <p>Summed in the database rather than in Java because the alternative is loading every
     * entry an account has ever had in order to add up two numbers. Returns {@code null} for an
     * account with no entries, which callers read as zero — SQL's {@code SUM} over no rows is
     * null, not 0, and {@code COALESCE} inside the query would hide the difference between "no
     * entries" and "entries that cancel out" from anyone reading it here.
     */
    @Query("""
            SELECT SUM(CASE WHEN e.direction = com.plata.ledger.enums.EntryDirection.CREDIT
                            THEN e.amount ELSE -e.amount END)
            FROM LedgerEntry e
            WHERE e.accountId = :accountId
            """)
    Long sumSignedAmountByAccountId(@Param("accountId") UUID accountId);

    /**
     * Balances for several accounts at once, as {@code [accountId, balance]} rows.
     *
     * <p>Exists so that listing a customer's accounts is one query rather than one per account.
     */
    @Query("""
            SELECT e.accountId,
                   SUM(CASE WHEN e.direction = com.plata.ledger.enums.EntryDirection.CREDIT
                            THEN e.amount ELSE -e.amount END)
            FROM LedgerEntry e
            WHERE e.accountId IN :accountIds
            GROUP BY e.accountId
            """)
    List<Object[]> sumSignedAmountByAccountIds(@Param("accountIds") Collection<UUID> accountIds);

    /**
     * One page of an account's entries, newest first, with the transaction already joined.
     *
     * <p>The fetch join is what keeps a page of history to a single query despite the lazy
     * association on {@link LedgerEntry#getTransaction()}.
     */
    @Query(value = """
            SELECT e FROM LedgerEntry e
            JOIN FETCH e.transaction
            WHERE e.accountId = :accountId
            ORDER BY e.createdAt DESC, e.id DESC
            """,
            countQuery = "SELECT COUNT(e) FROM LedgerEntry e WHERE e.accountId = :accountId")
    Page<LedgerEntry> findPageByAccountId(@Param("accountId") UUID accountId, Pageable pageable);

    /** Every entry belonging to the given transactions — used to resolve counterparties. */
    @Query("SELECT e FROM LedgerEntry e WHERE e.transaction.id IN :transactionIds")
    List<LedgerEntry> findAllByTransactionIds(@Param("transactionIds") Collection<UUID> transactionIds);

    boolean existsByAccountId(UUID accountId);

    /**
     * Turns the {@code [accountId, balance]} rows above into a map, keeping the cast to
     * {@code Object[]} in one place instead of at every call site.
     */
    default Map<UUID, Long> balancesOf(Collection<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        return sumSignedAmountByAccountIds(accountIds).stream()
                .collect(java.util.stream.Collectors.toMap(
                        row -> (UUID) row[0],
                        row -> ((Number) row[1]).longValue()));
    }
}
