package com.plata.account.exception;

import com.plata.common.money.Currency;

/**
 * No SYSTEM account exists for a currency, so a deposit or withdrawal has nothing to balance
 * against.
 *
 * <p>Migration V11 seeds one per currency, so this can only mean a currency was added to the
 * enum without a migration creating its counterpart. That is a deployment fault rather than
 * anything the caller did, so it is left to surface as a 500.
 */
public class SystemAccountMissingException extends IllegalStateException {

    public SystemAccountMissingException(Currency currency) {
        super("No SYSTEM account exists for " + currency
                + "; migration V11 seeds one per currency, so this currency was added without one");
    }
}
