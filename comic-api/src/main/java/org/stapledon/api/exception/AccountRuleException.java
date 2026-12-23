package org.stapledon.api.exception;

/**
 * A new account detail breaks a rule. Unlike other bad input, the message is written for the user and is sent to them.
 */
public class AccountRuleException extends RuntimeException {

    public AccountRuleException(String message) {
        super(message);
    }
}
