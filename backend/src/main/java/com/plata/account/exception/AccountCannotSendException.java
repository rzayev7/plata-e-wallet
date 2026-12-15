package com.plata.account.exception;

import com.plata.account.enums.AccountStatus;
import java.util.UUID;

public class AccountCannotSendException extends RuntimeException {

    public AccountCannotSendException(UUID accountId, AccountStatus status) {
        super("Account " + accountId + " is " + status + " and cannot send money");
    }
}
