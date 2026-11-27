package com.rayler.exception;

/** Thrown on login/API access when the account is banned. The message is already localized (reason / expiry included). */
public class AccountBannedException extends RuntimeException {
    public AccountBannedException(String localizedMessage) { super(localizedMessage); }
}
