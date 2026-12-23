package org.stapledon.core.user.service;

import org.springframework.stereotype.Service;
import org.stapledon.api.dto.user.User;
import org.stapledon.api.dto.user.UserConfig;
import org.stapledon.api.dto.user.UserRegistrationDto;
import org.stapledon.common.util.LogContext;
import org.stapledon.infrastructure.config.ConfigurationFacade;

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
 * The user accounts, kept in memory and in {@code users.json} through {@link ConfigurationFacade}.
 * <p>
 * Each change holds the lock from reading the accounts until they are saved, so no two changes overlap. Password hashing is slow on purpose and is done
 * outside it.
 */
@Slf4j
@ToString(onlyExplicitlyIncluded = true)
@Service
@RequiredArgsConstructor
public class UserService {

    private final ConfigurationFacade configurationFacade;

    private UserConfig userConfig;

    /**
     * Registers a new user. Empty when a detail is missing, the username or email address is taken or the account can't be saved.
     */
    public Optional<User> registerUser(UserRegistrationDto registrationDto) {
        if (registrationDto == null || isMissing(registrationDto.getUsername()) || isMissing(registrationDto.getPassword())) {
            log.warn("Cannot register user: Missing required fields (username or password)");
            return Optional.empty();
        }

        String username = registrationDto.getUsername();
        try {
            String passwordHash = BCrypt.hashpw(registrationDto.getPassword(), BCrypt.gensalt());
            synchronized (this) {
                if (existsByUsername(username)) {
                    log.warn("Username already exists: {}", username);
                    return Optional.empty();
                }
                if (isEmailTaken(registrationDto.getEmail(), username)) {
                    log.warn("Cannot register user {}: their email address belongs to another account", username);
                    return Optional.empty();
                }
                OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                return save(User.builder()
                        .username(username)
                        .passwordHash(passwordHash)
                        .email(registrationDto.getEmail())
                        .displayName(registrationDto.getDisplayName())
                        .created(now)
                        // Tokens of a deleted account with the same username don't open this one
                        .tokensInvalidatedBefore(now)
                        .roles(new ArrayList<>(List.of("USER")))
                        .build());
            }
        } catch (Exception e) {
            log.error("Failed to register user {}", username, e);
            return Optional.empty();
        }
    }

    /**
     * The user with this password, whose last login becomes now. Empty when there is no such user or the password is wrong.
     */
    public Optional<User> authenticateUser(String username, String password) {
        try {
            if (!isPassword(username, password)) {
                log.debug("Authentication failed for user: {}", username);
                return Optional.empty();
            }
            synchronized (this) {
                Optional<User> user = getUser(username);
                user.ifPresent(found -> {
                    found.setLastLogin(OffsetDateTime.now(ZoneOffset.UTC));
                    // Signing in worked even when this can't be saved
                    save(found);
                });
                return user;
            }
        } catch (Exception e) {
            log.error("Failed to authenticate user {}", username, e);
            return Optional.empty();
        }
    }

    /**
     * The user with this username. Also empty when the accounts can't be read.
     */
    public synchronized Optional<User> getUser(String username) {
        if (isMissing(username)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(users().getUsers().get(username));
        } catch (Exception e) {
            log.error("Failed to get user {}", username, e);
            return Optional.empty();
        }
    }

    /**
     * Changes a user's display name, email and roles, each only when {@code user} gives one. Empty when the new email address is another account's.
     */
    public synchronized Optional<User> updateUser(User user) {
        if (user == null) {
            return Optional.empty();
        }
        Optional<User> stored = getUser(user.getUsername());
        if (stored.isEmpty()) {
            log.warn("User not found for update: {}", user.getUsername());
            return Optional.empty();
        }

        User existing = stored.get();
        if (user.getEmail() != null && !user.getEmail().equalsIgnoreCase(existing.getEmail()) && isEmailTaken(user.getEmail(), user.getUsername())) {
            log.warn("Cannot update user {}: the new email address belongs to another account", user.getUsername());
            return Optional.empty();
        }
        Optional.ofNullable(user.getDisplayName()).ifPresent(existing::setDisplayName);
        Optional.ofNullable(user.getEmail()).ifPresent(existing::setEmail);
        if (user.getRoles() != null && !user.getRoles().isEmpty()) {
            if (!user.getRoles().equals(existing.getRoles())) {
                // The acting admin is in the log context (user=...)
                log.info("AUDIT roles changed for user {}: {} -> {}", user.getUsername(), existing.getRoles(), user.getRoles());
            }
            existing.setRoles(user.getRoles());
        }
        return save(existing);
    }

    /**
     * True when this is the user's password.
     */
    public boolean isPassword(String username, String password) {
        return !isMissing(password) && getUser(username)
                .map(User::getPasswordHash)
                .filter(hash -> BCrypt.checkpw(password, hash))
                .isPresent();
    }

    /**
     * Changes a user's password and revokes every token issued before.
     */
    public Optional<User> updatePassword(String username, String newPassword) {
        if (isMissing(newPassword)) {
            log.warn("Cannot update password: the new one is empty");
            return Optional.empty();
        }
        String passwordHash = BCrypt.hashpw(newPassword, BCrypt.gensalt());
        return updateAndRevokeTokens(username, user -> user.setPasswordHash(passwordHash));
    }

    /**
     * Revokes every token issued to a user so far.
     */
    public Optional<User> revokeTokens(String username) {
        return updateAndRevokeTokens(username, _ -> { });
    }

    /**
     * Whether the username is taken, whatever its capitals. Unlike {@link #getUser}, throws when the accounts can't be read.
     */
    public synchronized boolean existsByUsername(String username) {
        return users().getUsers().keySet().stream().anyMatch(username::equalsIgnoreCase);
    }

    /**
     * Whether an account other than {@code username}'s has this email address, whatever its capitals. Throws when the accounts can't be read.
     */
    public synchronized boolean isEmailTaken(String email, String username) {
        return email != null && users().getUsers().values().stream()
                .anyMatch(user -> email.equalsIgnoreCase(user.getEmail()) && !user.getUsername().equals(username));
    }

    /**
     * The first user with this email address, whatever its capitals.
     */
    public synchronized Optional<User> findByEmail(String email) {
        log.debug("Finding user by email {}", LogContext.maskEmail(email));
        return users().getUsers().values().stream()
                .filter(user -> email.equalsIgnoreCase(user.getEmail()))
                .findFirst();
    }

    /**
     * Deletes a user. False when there is no such user or the change can't be saved.
     */
    public synchronized boolean deleteUser(String username) {
        if (getUser(username).isEmpty()) {
            log.warn("User not found for deletion: {}", username);
            return false;
        }
        users().getUsers().remove(username);
        return configurationFacade.saveUserConfig(users());
    }

    private synchronized Optional<User> updateAndRevokeTokens(String username, Consumer<User> change) {
        Optional<User> stored = getUser(username);
        if (stored.isEmpty()) {
            log.warn("Cannot revoke tokens: no such user: {}", username);
            return Optional.empty();
        }

        User user = stored.get();
        change.accept(user);
        user.setTokensInvalidatedBefore(OffsetDateTime.now(ZoneOffset.UTC));
        Optional<User> saved = save(user);
        saved.ifPresent(_ -> log.info("Tokens revoked for user: {}", username));
        return saved;
    }

    // Under the lock. Empty when the file couldn't be written
    private Optional<User> save(User user) {
        users().getUsers().put(user.getUsername(), user);
        if (!configurationFacade.saveUserConfig(users())) {
            log.warn("Change to user {} not saved: it is lost at the next restart", user.getUsername());
            return Optional.empty();
        }
        return Optional.of(user);
    }

    // Under the lock. A read failure propagates: keeping an empty config here would let the next save wipe every user
    private UserConfig users() {
        if (userConfig == null || userConfig.getUsers() == null) {
            userConfig = configurationFacade.loadUserConfig();
        }
        return userConfig;
    }

    private static boolean isMissing(String value) {
        return value == null || value.isEmpty();
    }
}
