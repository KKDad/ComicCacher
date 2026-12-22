package org.stapledon.infrastructure.security;

/**
 * What a token is for. Each token carries its type, and is only accepted for that use.
 */
public enum TokenType {
    ACCESS,
    PASSWORD_RESET,
    REFRESH
}
