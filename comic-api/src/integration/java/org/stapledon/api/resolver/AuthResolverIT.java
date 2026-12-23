package org.stapledon.api.resolver;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.stapledon.AbstractHttpGraphQlIntegrationTest;

import java.util.Locale;

import lombok.extern.slf4j.Slf4j;

/**
 * Integration test for AuthResolver GraphQL operations.
 * Updated for Spring Boot 4 standards.
 */
@Slf4j
class AuthResolverIT extends AbstractHttpGraphQlIntegrationTest {

    // --- GraphQL Constants ---
    private static final String QUERY_VALIDATE_TOKEN = "query { validateToken }";

    private static final String MUTATION_REGISTER = """
            mutation Register($input: RegisterInput!) {
                register(input: $input) {
                    token
                    refreshToken
                    username
                    displayName
                }
            }
            """;

    private static final String MUTATION_LOGIN = """
            mutation Login($input: LoginInput!) {
                login(input: $input) {
                    token
                    refreshToken
                    username
                }
            }
            """;

    private static final String MUTATION_REFRESH = """
            mutation Refresh($refreshToken: String!) {
                refreshToken(refreshToken: $refreshToken) {
                    token
                    refreshToken
                }
            }
            """;

    private static final String MUTATION_RESET_PASSWORD = """
            mutation ResetPassword($token: String!, $newPassword: String!) {
                resetPassword(token: $token, newPassword: $newPassword) {
                    token
                    refreshToken
                }
            }
            """;

    private static final String TEST_PASSWORD = "Password123";

    @Test
    void validateToken_withoutAuthentication_returnsFalse() {
        getGraphQlTester()
                .document(QUERY_VALIDATE_TOKEN)
                .execute()
                .errors().verify() // Ensure no unexpected errors
                .path("validateToken")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    @Test
    void register_withAWeakPassword_saysWhatIsWrong() {
        String username = generateUsername("weak");
        var input = new AuthResolver.RegisterInput(username, "password", username + "@test.com", "Test User");

        getGraphQlTester()
                .document(MUTATION_REGISTER)
                .variable("input", input)
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).first()
                        .satisfies(error -> assertThat(error.getMessage()).startsWith("Password must be")));
    }

    @Test
    void register_withATakenUsername_saysItIsTaken() {
        String username = generateUsername("taken");
        register(username);
        var again = new AuthResolver.RegisterInput(username, TEST_PASSWORD, "other-" + username + "@test.com", "Someone Else");

        getGraphQlTester()
                .document(MUTATION_REGISTER)
                .variable("input", again)
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).first()
                        .satisfies(error -> assertThat(error.getMessage()).isEqualTo("That username is taken. Choose another.")));
    }

    @Test
    void register_withValidInput_returnsAuthPayload() {
        String username = generateUsername("reg");
        var input = new AuthResolver.RegisterInput(username, TEST_PASSWORD, username + "@test.com", "Test User");

        getGraphQlTester()
                .document(MUTATION_REGISTER)
                .variable("input", input)
                .execute()
                .errors().verify()
                .path("register.username")
                .entity(String.class)
                .isEqualTo(username)
                .path("register.token")
                .entity(String.class)
                .satisfies(token -> assertThat(token).isNotEmpty());
    }

    @Test
    void login_withAnEmailAddress_returnsTheAccount() {
        String username = generateUsername("mail");
        register(username);

        getGraphQlTester()
                .document(MUTATION_LOGIN)
                .variable("input", new AuthResolver.LoginInput(username.toUpperCase(Locale.ROOT) + "@Test.com", TEST_PASSWORD))
                .execute()
                .errors().verify()
                .path("login.username").entity(String.class).isEqualTo(username);
    }

    @Test
    void login_withValidCredentials_returnsAuthPayload() {
        String username = generateUsername("login");
        var regInput = new AuthResolver.RegisterInput(username, TEST_PASSWORD, username + "@test.com", "Login Test");
        var loginInput = new AuthResolver.LoginInput(username, TEST_PASSWORD);

        // 1. Register the user using the inherited authentication context
        getGraphQlTester()
                .mutate()
                .headers(h -> h.setBearerAuth(authenticateUser()))
                .build()
                .document(MUTATION_REGISTER)
                .variable("input", regInput)
                .execute()
                .errors().verify()
                .path("register.username")
                .hasValue();

        // 2. Perform Login
        getGraphQlTester()
                .document(MUTATION_LOGIN)
                .variable("input", loginInput)
                .execute()
                .path("login.username")
                .entity(String.class)
                .isEqualTo(username)
                .path("login.token")
                .entity(String.class)
                .satisfies(token -> assertThat(token).isNotEmpty());
    }

    @Test
    void logout_revokesEarlierTokensButNotALoginStraightAfter() {
        String username = generateUsername("logout");
        Tokens before = register(username);

        as(before.token()).document("mutation { logout }").execute().errors().verify()
                .path("logout").entity(Boolean.class).isEqualTo(true);
        Tokens after = tokens("login", getGraphQlTester().document(MUTATION_LOGIN).variable("input", new AuthResolver.LoginInput(username, TEST_PASSWORD)));

        assertRevoked(before);
        assertAccepted(after);
    }

    @Test
    void refreshToken_acceptsOnlyRefreshTokens() {
        String username = generateUsername("refresh");
        Tokens tokens = register(username);

        assertRejected(refresh(tokens.token()));
        assertRejected(refresh(jwtTokenUtil.generatePasswordResetToken(username)));
        assertRejected(refresh(""));
        assertAccepted(tokens("refreshToken", refresh(tokens.refreshToken())));
    }

    @Test
    void refreshToken_canBeUsedAgainByAParallelRequest() {
        Tokens tokens = register(generateUsername("parallel"));

        Tokens first = tokens("refreshToken", refresh(tokens.refreshToken()));
        Tokens second = tokens("refreshToken", refresh(tokens.refreshToken()));

        assertAccepted(first);
        assertAccepted(second);
    }

    @Test
    void resetPassword_revokesEarlierTokensAndReturnsWorkingOnes() {
        String username = generateUsername("reset");
        Tokens before = register(username);
        String resetToken = jwtTokenUtil.generatePasswordResetToken(username);

        Tokens after = tokens("resetPassword", resetPassword(resetToken));

        assertRevoked(before);
        assertAccepted(after);
        // The reset itself revoked the emailed token, so it works once
        assertRejected(resetPassword(resetToken));
    }

    @Test
    void resetPassword_acceptsOnlyPasswordResetTokens() {
        Tokens tokens = register(generateUsername("noreset"));

        assertRejected(resetPassword(tokens.token()));
        assertRejected(resetPassword(tokens.refreshToken()));
        assertAccepted(tokens);
    }

    private Tokens register(String username) {
        var input = new AuthResolver.RegisterInput(username, TEST_PASSWORD, username + "@test.com", "Test User");
        return tokens("register", getGraphQlTester().document(MUTATION_REGISTER).variable("input", input));
    }

    private GraphQlTester.Request<?> refresh(String token) {
        return getGraphQlTester().document(MUTATION_REFRESH).variable("refreshToken", token);
    }

    private GraphQlTester.Request<?> resetPassword(String token) {
        return getGraphQlTester().document(MUTATION_RESET_PASSWORD).variable("token", token).variable("newPassword", "Another_password1");
    }

    private HttpGraphQlTester as(String token) {
        return getGraphQlTester().mutate().headers(h -> h.setBearerAuth(token)).build();
    }

    private void assertAccepted(Tokens tokens) {
        as(tokens.token()).document(QUERY_VALIDATE_TOKEN).execute().errors().verify()
                .path("validateToken").entity(Boolean.class).isEqualTo(true);
        refresh(tokens.refreshToken()).execute().errors().verify();
    }

    private void assertRevoked(Tokens tokens) {
        as(tokens.token()).document(QUERY_VALIDATE_TOKEN).execute().errors().verify()
                .path("validateToken").entity(Boolean.class).isEqualTo(false);
        assertRejected(refresh(tokens.refreshToken()));
    }

    private static void assertRejected(GraphQlTester.Request<?> request) {
        request.execute().errors().satisfy(failedWith("UNAUTHORIZED", "UNAUTHENTICATED"));
    }

    private static Tokens tokens(String mutation, GraphQlTester.Request<?> request) {
        GraphQlTester.Traversable response = request.execute().errors().verify();
        return new Tokens(
                response.path(mutation + ".token").entity(String.class).get(),
                response.path(mutation + ".refreshToken").entity(String.class).get());
    }

    /**
     * Helper to generate unique usernames for test isolation.
     */
    private String generateUsername(String prefix) {
        return prefix + "_" + System.currentTimeMillis();
    }


    private record Tokens(String token, String refreshToken) {
    }
}
