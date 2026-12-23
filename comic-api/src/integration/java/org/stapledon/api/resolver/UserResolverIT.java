package org.stapledon.api.resolver;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.stapledon.AbstractHttpGraphQlIntegrationTest;
import org.stapledon.api.dto.user.User;
import org.stapledon.core.preference.service.PreferenceService;
import org.stapledon.core.user.service.UserService;
import org.stapledon.infrastructure.config.properties.JwtProperties;
import org.stapledon.infrastructure.security.JwtTokenUtil;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import lombok.extern.slf4j.Slf4j;

/**
 * Integration tests for UserResolver GraphQL operations.
 * Extends AbstractHttpGraphQlIntegrationTest for proper GraphQL testing setup.
 */
@Slf4j
class UserResolverIT extends AbstractHttpGraphQlIntegrationTest {

    private static final String USER_PASSWORD = "test_password";

    // --- GraphQL Queries ---
    private static final String QUERY_ME = """
            query {
                me {
                    username
                    email
                    displayName
                    roles
                }
            }
            """;

    private static final String MUTATION_UPDATE_PROFILE = """
            mutation UpdateProfile($input: UpdateProfileInput!) {
                updateProfile(input: $input) {
                    user {
                        username
                        email
                        displayName
                    }
                    errors { field message }
                }
            }
            """;

    private static final String MUTATION_UPDATE_PASSWORD = """
            mutation UpdatePassword($currentPassword: String!, $newPassword: String!) {
                updatePassword(currentPassword: $currentPassword, newPassword: $newPassword) {
                    success
                    errors { code field message }
                }
            }
            """;

    private static final String MUTATION_DELETE_ACCOUNT = """
            mutation {
                deleteAccount(username: "nobody") {
                    success
                }
            }
            """;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private PreferenceService preferenceService;

    @Autowired
    private UserService userService;

    // =========================================================================
    // Query Tests
    // =========================================================================

    @Test
    void me_withoutAuthentication_returnsUnauthenticatedError() {
        getGraphQlTester()
                .document(QUERY_ME)
                .execute()
                .errors().satisfy(failedWith("UNAUTHORIZED", "UNAUTHENTICATED"));
    }

    @Test
    void me_withAnExpiredToken_returnsUnauthenticatedError() {
        givens.givenUser();
        JwtTokenUtil issuesExpired = new JwtTokenUtil(JwtProperties.builder().secret(jwtProperties.getSecret()).expiration(-60_000).build());

        assertUnauthenticated(issuesExpired.generateToken(userService.getUser(TEST_USER).orElseThrow()));
    }

    @Test
    void me_withATokenThatCannotBeCheckedAgainstTheCutoff_returnsUnauthenticatedError() {
        givens.givenUser();
        String withoutIssueTime = Jwts.builder().subject(TEST_USER).claim("type", "ACCESS")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(jwtProperties.getSecret().getBytes(StandardCharsets.UTF_8)))
                .compact();

        assertUnauthenticated(withoutIssueTime);
    }

    @Test
    void me_withARefreshOrPasswordResetToken_returnsUnauthenticatedError() {
        givens.givenUser();
        User user = userService.getUser(TEST_USER).orElseThrow();

        assertUnauthenticated(jwtTokenUtil.generateRefreshToken(user));
        assertUnauthenticated(jwtTokenUtil.generatePasswordResetToken(TEST_USER));
    }

    @Test
    void me_afterTheAccountIsDeleted_returnsUnauthenticatedError() {
        String jwtToken = authenticateUser();
        userService.deleteUser(TEST_USER);

        assertUnauthenticated(jwtToken);
    }

    @Test
    void aRoleChangeAppliesToTokensAlreadyIssued() {
        String jwtToken = authenticateUser();
        as(jwtToken).document(MUTATION_DELETE_ACCOUNT).execute()
                .errors().satisfy(failedWith("FORBIDDEN", "FORBIDDEN"));

        userService.updateUser(User.builder().username(TEST_USER).roles(List.of("ADMIN")).build());
        as(jwtToken).document(MUTATION_DELETE_ACCOUNT).execute()
                .errors().verify()
                .path("deleteAccount.success").entity(Boolean.class).isEqualTo(false);

        userService.updateUser(User.builder().username(TEST_USER).roles(List.of("USER")).build());
        as(jwtToken).document(MUTATION_DELETE_ACCOUNT).execute()
                .errors().satisfy(failedWith("FORBIDDEN", "FORBIDDEN"));
    }

    @Test
    void me_withAuthentication_returnsUserProfile() {
        // Create and authenticate a test user
        String jwtToken = authenticateUser();

        getGraphQlTester()
                .mutate()
                .headers(h -> h.setBearerAuth(jwtToken))
                .build()
                .document(QUERY_ME)
                .execute()
                .errors().verify()
                .path("me.username")
                .entity(String.class)
                .satisfies(username -> assertThat(username).isNotEmpty())
                .path("me.roles")
                .entityList(String.class)
                .hasSizeGreaterThan(0);
    }

    // =========================================================================
    // Mutation Tests
    // =========================================================================

    @Test
    void updateProfile_withAuthentication_updatesDisplayName() {
        // Create and authenticate a test user
        String jwtToken = authenticateUser();

        var input = new UserResolver.UpdateProfileInput(null, "Updated Display Name");

        getGraphQlTester()
                .mutate()
                .headers(h -> h.setBearerAuth(jwtToken))
                .build()
                .document(MUTATION_UPDATE_PROFILE)
                .variable("input", input)
                .execute()
                .errors().verify()
                .path("updateProfile.user.displayName")
                .entity(String.class)
                .isEqualTo("Updated Display Name");
    }

    @Test
    void updateProfile_withAnotherAccountsEmail_changesNothing() {
        givens.givenAdministrator();
        String jwtToken = authenticateUser();

        as(jwtToken).document(MUTATION_UPDATE_PROFILE)
                .variable("input", new UserResolver.UpdateProfileInput("Admin@Stapledon.ca", null))
                .execute()
                .errors().verify()
                .path("updateProfile.errors[0].field").entity(String.class).isEqualTo("email");
    }

    @Test
    void deleteAccount_dropsThePreferencesToo() {
        authenticateUser();
        preferenceService.updateLastRead(TEST_USER, 1, LocalDate.of(2026, 12, 20));

        as(givens.givenAdministrator().roles(List.of("ADMIN")).authenticate())
                .document("mutation { deleteAccount(username: \"" + TEST_USER + "\") { success } }")
                .execute()
                .errors().verify()
                .path("deleteAccount.success").entity(Boolean.class).isEqualTo(true);

        assertThat(preferenceService.getPreference(TEST_USER)).get().satisfies(preference -> assertThat(preference.getLastReadDates()).isEmpty());
    }

    @Test
    void updatePassword_withTheCurrentPassword_changesItAndEndsTheSession() {
        String jwtToken = authenticateUser();

        as(jwtToken).document(MUTATION_UPDATE_PASSWORD)
                .variable("currentPassword", USER_PASSWORD)
                .variable("newPassword", "Another_password1")
                .execute()
                .errors().verify()
                .path("updatePassword.success").entity(Boolean.class).isEqualTo(true)
                .path("updatePassword.errors").entityList(Object.class).hasSize(0);

        assertThat(userService.authenticateUser(TEST_USER, "Another_password1")).isPresent();
        assertUnauthenticated(jwtToken);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "wrong_password"})
    void updatePassword_withAWrongCurrentPassword_changesNothing(String currentPassword) {
        String jwtToken = authenticateUser();

        as(jwtToken).document(MUTATION_UPDATE_PASSWORD)
                .variable("currentPassword", currentPassword)
                .variable("newPassword", "Another_password1")
                .execute()
                .errors().verify()
                .path("updatePassword.success").entity(Boolean.class).isEqualTo(false)
                .path("updatePassword.errors[0].code").entity(String.class).isEqualTo("INVALID_CREDENTIALS")
                .path("updatePassword.errors[0].field").entity(String.class).isEqualTo("currentPassword");

        assertThat(userService.authenticateUser(TEST_USER, USER_PASSWORD)).isPresent();
        as(jwtToken).document(QUERY_ME).execute().errors().verify();
    }

    private HttpGraphQlTester as(String token) {
        return getGraphQlTester().mutate().headers(h -> h.setBearerAuth(token)).build();
    }

    private void assertUnauthenticated(String token) {
        as(token).document(QUERY_ME).execute().errors().satisfy(failedWith("UNAUTHORIZED", "UNAUTHENTICATED"));
    }
}
