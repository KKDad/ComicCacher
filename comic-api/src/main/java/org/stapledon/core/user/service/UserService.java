package org.stapledon.core.user.service;

import org.stapledon.api.dto.user.User;
import org.stapledon.api.dto.user.UserRegistrationDto;

import java.util.Optional;

public interface UserService {

    /**
     * Register a new user.
     */
    Optional<User> registerUser(UserRegistrationDto registrationDto);

    /**
     * Authenticate a user.
     */
    Optional<User> authenticateUser(String username, String password);

    /**
     * Get a user by username.
     */
    Optional<User> getUser(String username);

    /**
     * Update a user's profile.
     */
    Optional<User> updateUser(User user);

    /**
     * True when this is the user's password.
     */
    boolean isPassword(String username, String password);

    /**
     * Update a user's password and revoke every token issued before.
     */
    Optional<User> updatePassword(String username, String newPassword);

    /**
     * Revoke every token issued to a user so far.
     */
    Optional<User> revokeTokens(String username);

    boolean existsByUsername(String username);

    /**
     * Find a user by their email address.
     */
    Optional<User> findByEmail(String email);

    /**
     * Delete a user by username.
     */
    boolean deleteUser(String username);
}