package com.plata.ledger.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.plata.common.money.Currency;
import com.plata.ledger.enums.EntryDirection;
import com.plata.ledger.enums.TransactionType;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The invariant under test is the one the ledger exists for: a transaction's entries sum to zero,
 * so money is never created or destroyed by recording a movement.
 */
class LedgerTransactionTest {

    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final UUID COUNTERPARTY = UUID.randomUUID();

    @Test
    @DisplayName("a deposit credits the account and debits the system account")
    void depositCreditsAccountAndDebitsSystem() {
        LedgerTransaction deposit =
                LedgerTransaction.deposit(ACCOUNT, COUNTERPARTY, 1_000L, Currency.AZN, "Payday");

        assertThat(deposit.getType()).isEqualTo(TransactionType.DEPOSIT);
        assertThat(deposit.getAmount()).isEqualTo(1_000L);
        assertThat(deposit.getReference()).isEqualTo("Payday");
        assertThat(deposit.balanced()).isTrue();

        assertThat(deposit.entryFor(ACCOUNT).getDirection()).isEqualTo(EntryDirection.CREDIT);
        assertThat(deposit.entryFor(COUNTERPARTY).getDirection()).isEqualTo(EntryDirection.DEBIT);
    }

    @Test
    @DisplayName("a withdrawal debits the account and credits the system account")
    void withdrawalDebitsAccountAndCreditsSystem() {
        LedgerTransaction withdrawal =
                LedgerTransaction.withdrawal(ACCOUNT, COUNTERPARTY, 250L, Currency.USD, null);

        assertThat(withdrawal.balanced()).isTrue();
        assertThat(withdrawal.entryFor(ACCOUNT).getDirection()).isEqualTo(EntryDirection.DEBIT);
        assertThat(withdrawal.entryFor(COUNTERPARTY).getDirection()).isEqualTo(EntryDirection.CREDIT);
    }

    @Test
    @DisplayName("a transfer debits the source and credits the destination")
    void transferDebitsSourceAndCreditsDestination() {
        LedgerTransaction transfer =
                LedgerTransaction.transfer(ACCOUNT, COUNTERPARTY, 500L, Currency.EUR, "Rent");

        assertThat(transfer.balanced()).isTrue();
        assertThat(transfer.entryFor(ACCOUNT).getDirection()).isEqualTo(EntryDirection.DEBIT);
        assertThat(transfer.entryFor(COUNTERPARTY).getDirection()).isEqualTo(EntryDirection.CREDIT);
        assertThat(transfer.counterpartyOf(ACCOUNT)).isEqualTo(COUNTERPARTY);
        assertThat(transfer.counterpartyOf(COUNTERPARTY)).isEqualTo(ACCOUNT);
    }

    @Test
    @DisplayName("every movement writes exactly two entries whose signed amounts cancel out")
    void entriesAlwaysCancelOut() {
        LedgerTransaction transfer =
                LedgerTransaction.transfer(ACCOUNT, COUNTERPARTY, 7_777L, Currency.AZN, null);

        assertThat(transfer.getEntries()).hasSize(2);
        assertThat(transfer.getEntries().stream().mapToLong(LedgerEntry::signedAmount).sum())
                .isZero();
        // Amounts are positive on both sides; only the direction differs.
        assertThat(transfer.getEntries()).allSatisfy(entry ->
                assertThat(entry.getAmount()).isEqualTo(7_777L));
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, -5_000L})
    @DisplayName("an amount of zero or less is refused")
    void refusesNonPositiveAmounts(long amount) {
        assertThatThrownBy(() ->
                LedgerTransaction.deposit(ACCOUNT, COUNTERPARTY, amount, Currency.AZN, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("greater than zero");
    }

    @Test
    @DisplayName("a transaction cannot name the same account on both sides")
    void refusesSelfReferentialTransaction() {
        // Would balance perfectly while moving nothing, so it has to be caught here rather than
        // by the balance check.
        assertThatThrownBy(() ->
                LedgerTransaction.transfer(ACCOUNT, ACCOUNT, 100L, Currency.AZN, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot name one account twice");
    }

    @Test
    @DisplayName("a blank reference is stored as absent rather than as empty text")
    void blankReferenceBecomesNull() {
        LedgerTransaction transfer =
                LedgerTransaction.transfer(ACCOUNT, COUNTERPARTY, 100L, Currency.AZN, "   ");

        assertThat(transfer.getReference()).isNull();
    }

    @Test
    @DisplayName("a reference keeps its text but loses surrounding whitespace")
    void referenceIsTrimmed() {
        LedgerTransaction transfer =
                LedgerTransaction.transfer(ACCOUNT, COUNTERPARTY, 100L, Currency.AZN, "  Coffee  ");

        assertThat(transfer.getReference()).isEqualTo("Coffee");
    }

    @Test
    @DisplayName("entries cannot be added through the exposed collection")
    void entriesAreNotModifiableFromOutside() {
        LedgerTransaction transfer =
                LedgerTransaction.transfer(ACCOUNT, COUNTERPARTY, 100L, Currency.AZN, null);

        // An unbalanced transaction would otherwise be one add() away.
        assertThatThrownBy(() -> transfer.getEntries().add(
                LedgerEntry.of(UUID.randomUUID(), EntryDirection.CREDIT, 1L, Currency.AZN)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("a credit counts upwards and a debit downwards")
    void signedAmountFollowsDirection() {
        LedgerEntry credit = LedgerEntry.of(ACCOUNT, EntryDirection.CREDIT, 300L, Currency.AZN);
        LedgerEntry debit = LedgerEntry.of(ACCOUNT, EntryDirection.DEBIT, 300L, Currency.AZN);

        assertThat(credit.signedAmount()).isEqualTo(300L);
        assertThat(debit.signedAmount()).isEqualTo(-300L);
    }
}
