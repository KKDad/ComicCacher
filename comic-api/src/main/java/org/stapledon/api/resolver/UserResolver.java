package org.stapledon.api.resolver;

import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.stapledon.api.dto.ErrorCode;
import org.stapledon.api.dto.payload.MutationPayloads.DeleteAccountPayload;
import org.stapledon.api.dto.payload.MutationPayloads.UpdatePasswordPayload;
import org.stapledon.api.dto.payload.MutationPayloads.UpdateProfilePayload;
import org.stapledon.api.dto.payload.UserError;
import org.stapledon.api.dto.user.User;
import org.stapledon.core.auth.model.AuthenticationException;
import org.stapledon.core.preference.service.PreferenceService;
import org.stapledon.core.user.service.AccountRules;
import org.stapledon.core.user.service.UserService;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * GraphQL resolver for User operations.
 * Implements queries and mutations defined in comics-schema.graphql.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class UserResolver {

    private final PreferenceService preferenceService;
    private final UserService userService;

    // =========================================================================
    // Queries
    // =========================================================================

    /**
     * Get the current authenticated user's profile.
     * Maps to the "me" query in the schema.
     */
    @QueryMapping
    @PreAuthorize("isAuthenticated()")
    public User me(@AuthenticationPrincipal UserDetails userDetails) {
        log.debug("Getting profile for user: {}", userDetails.getUsername());
        return userService.getUser(userDetails.getUsername())
                .orElse(null);
    }

    // =========================================================================
    // Mutations
    // =========================================================================

    /**
     * Update the current user's profile.
     */
    @MutationMapping
    @PreAuthorize("isAuthenticated()")
    public UpdateProfilePayload updateProfile(
            @AuthenticationPrincipal UserDetails userDetails,
            @Argument UpdateProfileInput input) {

        log.info("Updating profile for user: {}", userDetails.getUsername());

        // Get current user
        User currentUser = userService.getUser(userDetails.getUsername())
                .orElseThrow(() -> new AuthenticationException("User not found"));

        List<UserError> problems = Stream.of(
                        Optional.ofNullable(input.email()).flatMap(AccountRules::emailProblem).map(problem -> invalid(problem, "email")),
                        AccountRules.displayNameProblem(input.displayName()).map(problem -> invalid(problem, "displayName")))
                .flatMap(Optional::stream)
                .toList();
        if (!problems.isEmpty()) {
            return new UpdateProfilePayload(currentUser, problems);
        }

        if (input.email() != null && !input.email().equalsIgnoreCase(currentUser.getEmail()) && userService.isEmailTaken(input.email(), currentUser.getUsername())) {
            return new UpdateProfilePayload(currentUser, List.of(invalid("That email address already has an account.", "email")));
        }

        // Update fields if provided
        User updatedUser = User.builder()
                .username(currentUser.getUsername())
                .email(input.email() != null ? input.email() : currentUser.getEmail())
                .displayName(input.displayName() != null ? input.displayName() : currentUser.getDisplayName())
                .created(currentUser.getCreated())
                .lastLogin(currentUser.getLastLogin())
                .roles(currentUser.getRoles())
                .build();

        User result = userService.updateUser(updatedUser)
                .orElseThrow(() -> new AuthenticationException("Failed to update profile"));
        return new UpdateProfilePayload(result, List.of());
    }

    /**
     * Update the current user's password, which ends all their sessions. The current password is required too.
     */
    @MutationMapping
    @PreAuthorize("isAuthenticated()")
    public UpdatePasswordPayload updatePassword(
            @AuthenticationPrincipal UserDetails userDetails,
            @Argument String currentPassword,
            @Argument String newPassword) {

        Optional<String> problem = AccountRules.passwordProblem(newPassword);
        if (problem.isPresent()) {
            return new UpdatePasswordPayload(false, List.of(invalid(problem.get(), "newPassword")));
        }

        String username = userDetails.getUsername();
        if (!userService.isPassword(username, currentPassword)) {
            log.warn("Password change rejected for user {}: wrong current password", username);
            return new UpdatePasswordPayload(false, List.of(new UserError("The current password is incorrect.", "currentPassword", ErrorCode.INVALID_CREDENTIALS)));
        }

        log.info("Updating password for user: {}", username);

        boolean updated = userService.updatePassword(username, newPassword).isPresent();
        return new UpdatePasswordPayload(updated, List.of());
    }

    /**
     * Delete a user account with its favorites and reading positions (admin only).
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public DeleteAccountPayload deleteAccount(@Argument String username) {
        boolean deleted = userService.deleteUser(username);
        if (deleted) {
            preferenceService.forgetUser(username);
        }
        log.info("AUDIT user account delete: username={}, deleted={}", username, deleted);
        return new DeleteAccountPayload(deleted, List.of());
    }

    private static UserError invalid(String message, String field) {
        return new UserError(message, field, ErrorCode.VALIDATION_ERROR);
    }

    // =========================================================================
    // Record Types for GraphQL Input
    // =========================================================================

    public record UpdateProfileInput(String email, String displayName) {
    }
}
