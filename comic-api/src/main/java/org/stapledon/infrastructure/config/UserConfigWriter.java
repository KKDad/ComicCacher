package org.stapledon.infrastructure.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.stapledon.api.dto.user.User;
import org.stapledon.api.dto.user.UserConfig;
import org.stapledon.api.dto.user.UserRegistrationDto;
import org.stapledon.common.config.CacheProperties;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.mindrot.jbcrypt.BCrypt;

/**
 * Loads, authenticates and saves the users in {@code users.json}, through {@link ConfigurationFacade}.
 */
@Slf4j
@ToString
@Component
@RequiredArgsConstructor
public class UserConfigWriter {
    @Qualifier("gsonWithLocalDate")
    private final Gson gson;
    private final CacheProperties cacheProperties;
    private final ConfigurationFacade configurationFacade;

    private UserConfig userConfig;

    /**
     * Save a user to the users.json file.
     */
    public boolean saveUser(User user) {
        if (user == null || user.getUsername() == null || user.getUsername().isEmpty()) {
            log.warn("Cannot save user: User or username is null/empty");
            return false;
        }

        try {
            // Ensure users are loaded before saving
            loadUsers();

            // Add user to map
            userConfig.getUsers().put(user.getUsername(), user);
            log.debug("Saving user: {}", user.getUsername());

            // Save to file using the configuration facade
            return configurationFacade.saveUserConfig(userConfig);
        } catch (Exception e) {
            log.error("Failed to save user: {}", e.getMessage(), e);
            return false;
        }
    }

    /**
     * Register a new user.
     */
    public Optional<User> registerUser(UserRegistrationDto registrationDto) {
        // Validate input
        if (registrationDto == null
                || registrationDto.getUsername() == null || registrationDto.getUsername().isEmpty()
                || registrationDto.getPassword() == null || registrationDto.getPassword().isEmpty()) {
            log.warn("Cannot register user: Missing required fields (username or password)");
            return Optional.empty();
        }

        try {
            loadUsers();

            // Check if username already exists
            if (userConfig.getUsers().containsKey(registrationDto.getUsername())) {
                log.warn("Username already exists: {}", registrationDto.getUsername());
                return Optional.empty();
            }

            // Create new user with hashed password
            String hashedPassword = BCrypt.hashpw(registrationDto.getPassword(), BCrypt.gensalt());
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            User newUser = User.builder()
                    .username(registrationDto.getUsername())
                    .passwordHash(hashedPassword)
                    .email(registrationDto.getEmail())
                    .displayName(registrationDto.getDisplayName())
                    .created(now)
                    // Tokens of a deleted account with the same username don't open this one
                    .tokensInvalidatedBefore(now)
                    .roles(new ArrayList<>(List.of("USER")))
                    .build();

            // Save user by reusing saveUser method
            boolean saved = saveUser(newUser);
            if (!saved) {
                log.error("Failed to save new user during registration");
                return Optional.empty();
            }

            return Optional.of(newUser);
        } catch (Exception e) {
            log.error("Failed to register user: {}", e.getMessage(), e);
            return Optional.empty();
        }
    }

    /**
     * Authenticate a user.
     */
    public Optional<User> authenticateUser(String username, String password) {
        // Validate input
        if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
            log.warn("Cannot authenticate: Username or password is null/empty");
            return Optional.empty();
        }

        try {
            loadUsers();

            // Check if user exists
            if (!userConfig.getUsers().containsKey(username)) {
                log.debug("Authentication failed: User not found: {}", username);
                return Optional.empty();
            }

            User user = userConfig.getUsers().get(username);

            // Check for null password hash (shouldn't happen, but just in case)
            if (user.getPasswordHash() == null) {
                log.warn("User {} has null password hash", username);
                return Optional.empty();
            }

            // Verify password
            if (BCrypt.checkpw(password, user.getPasswordHash())) {
                // Update last login time
                user.setLastLogin(OffsetDateTime.now(ZoneOffset.UTC));
                boolean saved = saveUser(user);
                if (!saved) {
                    log.warn("Failed to update last login time for user: {}", username);
                    // Continue anyway, the authentication is still successful
                }
                return Optional.of(user);
            }

            // Password incorrect
            log.debug("Authentication failed: Invalid password for user: {}", username);
            return Optional.empty();
        } catch (Exception e) {
            log.error("Failed to authenticate user: {}", e.getMessage(), e);
            return Optional.empty();
        }
    }

    /**
     * Get a user by username.
     */
    public Optional<User> getUser(String username) {
        // Validate input
        if (username == null || username.isEmpty()) {
            log.warn("Cannot get user: Username is null/empty");
            return Optional.empty();
        }

        try {
            loadUsers();

            if (userConfig.getUsers().containsKey(username)) {
                return Optional.of(userConfig.getUsers().get(username));
            }

            log.debug("User not found: {}", username);
            return Optional.empty();
        } catch (Exception e) {
            log.error("Failed to get user: {}", e.getMessage(), e);
            return Optional.empty();
        }
    }

    /**
     * Update a user's profile.
     */
    public Optional<User> updateUser(User user) {
        // Validate input
        if (user == null || user.getUsername() == null || user.getUsername().isEmpty()) {
            log.warn("Cannot update user: User or username is null/empty");
            return Optional.empty();
        }

        try {
            loadUsers();

            // Check if user exists
            if (!userConfig.getUsers().containsKey(user.getUsername())) {
                log.warn("User not found for update: {}", user.getUsername());
                return Optional.empty();
            }

            // Update user while preserving sensitive fields
            User existingUser = userConfig.getUsers().get(user.getUsername());

            // Only update non-null fields
            if (user.getDisplayName() != null) {
                existingUser.setDisplayName(user.getDisplayName());
            }

            if (user.getEmail() != null) {
                existingUser.setEmail(user.getEmail());
            }

            // If roles are provided and not empty, update them
            if (user.getRoles() != null && !user.getRoles().isEmpty()) {
                if (!user.getRoles().equals(existingUser.getRoles())) {
                    // The acting admin is in the log context (user=...)
                    log.info("AUDIT roles changed for user {}: {} -> {}", user.getUsername(), existingUser.getRoles(), user.getRoles());
                }
                existingUser.setRoles(user.getRoles());
            }

            // Save the updated user
            boolean saved = saveUser(existingUser);
            if (!saved) {
                log.error("Failed to save updated user: {}", user.getUsername());
                return Optional.empty();
            }

            return Optional.of(existingUser);
        } catch (Exception e) {
            log.error("Failed to update user: {}", e.getMessage(), e);
            return Optional.empty();
        }
    }

    /**
     * True when this is the user's password.
     */
    public boolean isPassword(String username, String password) {
        return getUser(username)
                .map(User::getPasswordHash)
                .filter(hash -> BCrypt.checkpw(password, hash))
                .isPresent();
    }

    /**
     * Update a user's password and revoke every token issued before.
     */
    public Optional<User> updatePassword(String username, String newPassword) {
        // Validate input
        if (username == null || username.isEmpty() || newPassword == null || newPassword.isEmpty()) {
            log.warn("Cannot update password: Username or new password is null/empty");
            return Optional.empty();
        }

        String passwordHash = BCrypt.hashpw(newPassword, BCrypt.gensalt());
        return updateAndRevokeTokens(username, user -> user.setPasswordHash(passwordHash));
    }

    /**
     * Revoke every token issued to a user so far.
     */
    public Optional<User> revokeTokens(String username) {
        return updateAndRevokeTokens(username, _ -> { });
    }

    private Optional<User> updateAndRevokeTokens(String username, Consumer<User> change) {
        Optional<User> stored = getUser(username);
        if (stored.isEmpty()) {
            log.warn("Cannot revoke tokens: no such user: {}", username);
            return Optional.empty();
        }

        User user = stored.get();
        change.accept(user);
        user.setTokensInvalidatedBefore(OffsetDateTime.now(ZoneOffset.UTC));
        if (!saveUser(user)) {
            log.warn("Change to user {} not saved: it is lost at the next restart", username);
            return Optional.empty();
        }

        log.info("Tokens revoked for user: {}", username);
        return Optional.of(user);
    }

    /**
     * Load users from the users.json file.
     *
     * @throws JsonParseException if the file is malformed JSON
     */
    public UserConfig loadUsers() throws JsonParseException {
        // Return cached config if already loaded and valid
        if (userConfig != null && userConfig.getUsers() != null) {
            return userConfig;
        }

        // A read failure propagates: caching an empty config here would let the next save wipe every user
        userConfig = configurationFacade.loadUserConfig();
        return userConfig;
    }

    public boolean existsByUsername(String username) {
        loadUsers();
        return userConfig.getUsers().containsKey(username);
    }

    /**
     * Delete a user by username.
     */
    public boolean deleteUser(String username) {
        if (username == null || username.isEmpty()) {
            log.warn("Cannot delete user: Username is null/empty");
            return false;
        }

        try {
            loadUsers();
            if (!userConfig.getUsers().containsKey(username)) {
                log.warn("User not found for deletion: {}", username);
                return false;
            }
            userConfig.getUsers().remove(username);
            return configurationFacade.saveUserConfig(userConfig);
        } catch (Exception e) {
            log.error("Failed to delete user: {}", e.getMessage(), e);
            return false;
        }
    }
}