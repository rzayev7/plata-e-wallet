package com.plata.account.exception;

import java.util.UUID;

/**
 * An attempt to close an account that still holds money.
 *
 * <p>Reported rather than handled silently, because the two ways of "handling" it are both wrong:
 * closing anyway strands the balance in an account that can no longer send, and sweeping the
 * remainder somewhere automatically moves a customer's money without being asked.
 */
public class AccountNotEmptyException extends RuntimeException {

    public AccountNotEmptyException(UUID accountId, long balance) {
        super("Account " + accountId + " cannot be closed while it holds " + balance
                + " (minor units); withdraw or transfer the remaining balance first");
    }
}
