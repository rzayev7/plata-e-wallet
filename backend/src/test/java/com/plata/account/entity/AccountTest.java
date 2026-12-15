package com.plata.account.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.plata.account.enums.AccountStatus;
import com.plata.account.exception.AccountCannotReceiveException;
import com.plata.account.exception.AccountCannotSendException;
import com.plata.account.exception.AccountNotEmptyException;
import com.plata.account.exception.InsufficientFundsException;
import com.plata.account.exception.InvalidAccountStatusTransitionException;
import com.plata.common.money.Currency;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** The account's own rules: who may send, who may receive, and how its status may change. */
class AccountTest {

    private static final UUID OWNER = UUID.randomUUID();

    private static Account activeAccount() {
        return Account.openFor(OWNER, Currency.AZN, "Spending");
    }

    @Nested
    @DisplayName("opening")
    class Opening {

        @Test
        @DisplayName("a new account is active, owned, and named")
        void newAccountIsActive() {
            Account account = activeAccount();

            assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
            assertThat(account.getCurrency()).isEqualTo(Currency.AZN);
            assertThat(account.getName()).isEqualTo("Spending");
            assertThat(account.isOwnedBy(OWNER)).isTrue();
            assertThat(account.isOwnedBy(UUID.randomUUID())).isFalse();
        }

        @Test
        @DisplayName("an account opened without a name is named after its currency")
        void unnamedAccountFallsBackToCurrency() {
            assertThat(Account.openFor(OWNER, Currency.USD, null).getName()).isEqualTo("USD account");
            assertThat(Account.openFor(OWNER, Currency.EUR, "  ").getName()).isEqualTo("EUR account");
        }

        @Test
        @DisplayName("a name longer than the column allows is refused")
        void refusesOverlongName() {
            String tooLong = "x".repeat(Account.MAX_NAME_LENGTH + 1);

            assertThatThrownBy(() -> Account.openFor(OWNER, Currency.AZN, tooLong))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("at most");
        }

        @Test
        @DisplayName("a customer account must have an owner")
        void refusesMissingOwner() {
            assertThatThrownBy(() -> Account.openFor(null, Currency.AZN, "Nobody's"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("owner");
        }
    }

    @Nested
    @DisplayName("sending and receiving")
    class Movement {

        @Test
        @DisplayName("an active account with enough money may send")
        void activeAccountWithFundsMaySend() {
            assertThatCode(() -> activeAccount().assertCanSend(1_000L, 1_000L))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("sending more than the balance is refused")
        void refusesSendingMoreThanBalance() {
            assertThatThrownBy(() -> activeAccount().assertCanSend(999L, 1_000L))
                    .isInstanceOf(InsufficientFundsException.class);
        }

        @Test
        @DisplayName("a frozen account may receive but may not send")
        void frozenAccountReceivesButDoesNotSend() {
            Account account = activeAccount();
            account.freeze();

            assertThatCode(account::assertCanReceive).doesNotThrowAnyException();
            assertThatThrownBy(() -> account.assertCanSend(10_000L, 1L))
                    .isInstanceOf(AccountCannotSendException.class);
        }

        @Test
        @DisplayName("a closed account can neither send nor receive")
        void closedAccountDoesNeither() {
            Account account = activeAccount();
            account.close(0L);

            assertThatThrownBy(account::assertCanReceive)
                    .isInstanceOf(AccountCannotReceiveException.class);
            assertThatThrownBy(() -> account.assertCanSend(10_000L, 1L))
                    .isInstanceOf(AccountCannotSendException.class);
        }

        @Test
        @DisplayName("a non-positive amount is refused before any status check")
        void refusesNonPositiveAmount() {
            assertThatThrownBy(() -> activeAccount().assertCanSend(10_000L, 0L))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("greater than zero");
        }
    }

    @Nested
    @DisplayName("lifecycle")
    class Lifecycle {

        @Test
        @DisplayName("freezing and unfreezing move between ACTIVE and FROZEN")
        void freezeAndUnfreeze() {
            Account account = activeAccount();

            account.freeze();
            assertThat(account.getStatus()).isEqualTo(AccountStatus.FROZEN);

            account.unfreeze();
            assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        }

        @Test
        @DisplayName("an empty account closes")
        void closesWhenEmpty() {
            Account account = activeAccount();

            account.close(0L);

            assertThat(account.getStatus()).isEqualTo(AccountStatus.CLOSED);
        }

        @Test
        @DisplayName("an account holding money will not close")
        void refusesToCloseWithBalance() {
            Account account = activeAccount();

            assertThatThrownBy(() -> account.close(1L))
                    .isInstanceOf(AccountNotEmptyException.class);
            assertThat(account.getStatus())
                    .as("a refused close must leave the account as it was")
                    .isEqualTo(AccountStatus.ACTIVE);
        }

        @Test
        @DisplayName("a closed account cannot be reopened, unfrozen or renamed")
        void closedIsTerminal() {
            Account account = activeAccount();
            account.close(0L);

            assertThatThrownBy(account::unfreeze)
                    .isInstanceOf(InvalidAccountStatusTransitionException.class);
            assertThatThrownBy(account::freeze)
                    .isInstanceOf(InvalidAccountStatusTransitionException.class);
            assertThatThrownBy(() -> account.rename("Second life"))
                    .isInstanceOf(InvalidAccountStatusTransitionException.class);

            assertThat(account.getStatus()).isEqualTo(AccountStatus.CLOSED);
        }

        @Test
        @DisplayName("a frozen account can still be renamed and closed")
        void frozenAccountStaysManageable() {
            Account account = activeAccount();
            account.freeze();

            account.rename("Old savings");
            account.close(0L);

            assertThat(account.getName()).isEqualTo("Old savings");
            assertThat(account.getStatus()).isEqualTo(AccountStatus.CLOSED);
        }

        @Test
        @DisplayName("renaming trims the new name")
        void renameTrims() {
            Account account = activeAccount();

            account.rename("  Bills  ");

            assertThat(account.getName()).isEqualTo("Bills");
        }
    }
}
