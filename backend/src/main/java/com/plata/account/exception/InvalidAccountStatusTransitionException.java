package com.plata.account.exception;

import com.plata.account.enums.AccountStatus;
import java.util.UUID;

/** A status change the account's lifecycle does not allow — in practice, reopening a closed one. */
public class InvalidAccountStatusTransitionException extends RuntimeException {

    public InvalidAccountStatusTransitionException(
            UUID accountId, AccountStatus from, AccountStatus to, String reason) {
        super("Account " + accountId + " cannot move from " + from + " to " + to + ": " + reason);
    }
}
