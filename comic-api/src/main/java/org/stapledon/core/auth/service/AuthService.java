package org.stapledon.core.auth.service;

import org.stapledon.api.dto.auth.AuthRequest;
import org.stapledon.api.dto.auth.AuthResponse;
import org.stapledon.api.dto.user.UserRegistrationDto;

import java.util.Optional;

public interface AuthService {

    /**
     * Register a new user.
     */
    Optional<AuthResponse> register(UserRegistrationDto registrationDto);

    /**
     * Authenticate a user.
     */
    Optional<AuthResponse> login(AuthRequest authRequest);

    /**
     * Issue new tokens for a refresh token. Empty when it isn't accepted.
     */
    Optional<AuthResponse> refreshToken(String refreshToken);

    /**
     * Revoke every token issued to a user so far. False when that couldn't be saved.
     */
    boolean logout(String username);

    /**
     * Initiate a password reset by sending a reset email.
     * Always succeeds silently to prevent email enumeration.
     */
    void forgotPassword(String email);

    /**
     * Reset a user's password using a password-reset token, revoke every token issued before, and sign the user in.
     */
    Optional<AuthResponse> resetPassword(String token, String newPassword);
}