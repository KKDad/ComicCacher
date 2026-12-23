package org.stapledon.core.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatExceptionOfType;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.BadCredentialsException;
import org.stapledon.api.dto.auth.AuthRequest;
import org.stapledon.api.dto.auth.AuthResponse;
import org.stapledon.api.dto.user.User;
import org.stapledon.api.dto.user.UserRegistrationDto;
import org.stapledon.api.exception.AccountRuleException;
import org.stapledon.core.auth.model.AuthenticationException;
import org.stapledon.core.mail.service.MailService;
import org.stapledon.core.preference.service.PreferenceService;
import org.stapledon.core.user.service.UserService;
import org.stapledon.infrastructure.security.JwtTokenUtil;
import org.stapledon.infrastructure.security.TokenType;
import org.stapledon.infrastructure.security.TokenVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class JwtAuthServiceTest {

    @Mock
    private UserService userService;

    @Mock
    private JwtTokenUtil jwtTokenUtil;

    @Mock
    private TokenVerifier tokenVerifier;

    @Mock
    private MailService mailService;

    @Mock
    private PreferenceService preferenceService;

    private JwtAuthService authService;

    @BeforeEach
    void setUp() {
        authService = new JwtAuthService(userService, jwtTokenUtil, mailService, preferenceService, tokenVerifier);
    }

    @Test
    void registerShouldReturnAuthResponseForValidRegistration() {
        // Given
        UserRegistrationDto registrationDto = UserRegistrationDto.builder()
                .username("newuser")
                .password("password123")
                .email("newuser@example.com")
                .displayName("New User")
                .build();

        // Create a test user with specific display name that matches expected test
        // value
        User newUser = User.builder()
                .username("newuser")
                .passwordHash("hashedPassword")
                .email("newuser@example.com")
                .displayName("New User") // Explicit display name that matches test
                .created(OffsetDateTime.now())
                .roles(List.of("USER"))
                .userToken(UUID.randomUUID())
                .build();

        when(userService.registerUser(registrationDto)).thenReturn(Optional.of(newUser));
        when(jwtTokenUtil.generateToken(newUser)).thenReturn("jwtToken");
        when(jwtTokenUtil.generateRefreshToken(newUser)).thenReturn("refreshToken");

        // When
        Optional<AuthResponse> result = authService.register(registrationDto);

        // Then
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get().username()).isEqualTo("newuser");
        assertThat(result.get().displayName()).isEqualTo("New User");
        assertThat(result.get().token()).isEqualTo("jwtToken");
        assertThat(result.get().refreshToken()).isEqualTo("refreshToken");

        verify(userService).registerUser(registrationDto);
        verify(preferenceService).forgetUser("newuser");
        verify(jwtTokenUtil).generateToken(newUser);
        verify(jwtTokenUtil).generateRefreshToken(newUser);
    }

    @Test
    void registerShouldSayThatAUsernameIsTaken() {
        when(userService.existsByUsername("taken")).thenReturn(true);

        assertThatExceptionOfType(AccountRuleException.class)
                .isThrownBy(() -> authService.register(UserRegistrationDto.builder().username("taken").password("Password1").build()))
                .withMessageStartingWith("That username is taken");
    }

    @Test
    void registerShouldSayThatAnEmailHasAnAccount() {
        when(userService.isEmailTaken("taken@example.com", "newuser")).thenReturn(true);

        assertThatExceptionOfType(AccountRuleException.class)
                .isThrownBy(() -> authService.register(UserRegistrationDto.builder().username("newuser").password("Password1").email("taken@example.com").build()))
                .withMessageStartingWith("That email address already has an account");
    }

    @Test
    void registerShouldReturnEmptyForFailedRegistration() {
        // Given
        UserRegistrationDto registrationDto = UserRegistrationDto.builder()
                .username("existinguser")
                .password("password123")
                .email("existing@example.com")
                .displayName("Existing User")
                .build();

        when(userService.registerUser(registrationDto)).thenReturn(Optional.empty());

        // When
        Optional<AuthResponse> result = authService.register(registrationDto);

        // Then
        assertThat(result.isEmpty()).isTrue();
        verify(userService).registerUser(registrationDto);
        verifyNoInteractions(jwtTokenUtil, preferenceService);
    }

    @Test
    void loginShouldReturnAuthResponseForValidCredentials() {
        // Given
        AuthRequest authRequest = new AuthRequest("user", "password");

        User user = createTestUser("user");
        when(userService.authenticateUser(authRequest.username(), authRequest.password()))
                .thenReturn(Optional.of(user));
        when(jwtTokenUtil.generateToken(user)).thenReturn("jwtToken");
        when(jwtTokenUtil.generateRefreshToken(user)).thenReturn("refreshToken");

        // When
        Optional<AuthResponse> result = authService.login(authRequest);

        // Then
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get().username()).isEqualTo("user");
        assertThat(result.get().token()).isEqualTo("jwtToken");
        assertThat(result.get().refreshToken()).isEqualTo("refreshToken");

        verify(userService).authenticateUser(authRequest.username(), authRequest.password());
        verify(jwtTokenUtil).generateToken(user);
        verify(jwtTokenUtil).generateRefreshToken(user);
    }

    @Test
    void loginShouldThrowExceptionForInvalidCredentials() {
        // Given
        AuthRequest authRequest = new AuthRequest("user", "wrongpassword");

        when(userService.authenticateUser(authRequest.username(), authRequest.password())).thenReturn(Optional.empty());

        // When/Then
        assertThatExceptionOfType(BadCredentialsException.class).isThrownBy(() -> authService.login(authRequest));

        verify(userService).authenticateUser(authRequest.username(), authRequest.password());
        verifyNoInteractions(jwtTokenUtil);
    }

    @Test
    void refreshTokenShouldReturnNewTokensForAnAcceptedToken() {
        User user = createTestUser("user");
        when(tokenVerifier.verify("refreshToken", TokenType.REFRESH)).thenReturn(Optional.of(user));
        when(jwtTokenUtil.generateToken(user)).thenReturn("newJwtToken");
        when(jwtTokenUtil.generateRefreshToken(user)).thenReturn("newRefreshToken");

        assertThat(authService.refreshToken("refreshToken")).contains(new AuthResponse("newJwtToken", "newRefreshToken", "user", "Test user"));
    }

    @Test
    void refreshTokenShouldReturnEmptyForARejectedToken() {
        when(tokenVerifier.verify("refreshToken", TokenType.REFRESH)).thenReturn(Optional.empty());

        assertThat(authService.refreshToken("refreshToken")).isEmpty();
        verifyNoInteractions(jwtTokenUtil);
    }

    @Test
    void resetPasswordShouldChangeThePasswordBeforeIssuingTokens() {
        User user = createTestUser("user");
        when(tokenVerifier.verify("resetToken", TokenType.PASSWORD_RESET)).thenReturn(Optional.of(user));
        when(userService.updatePassword("user", "newPassword")).thenReturn(Optional.of(user));
        when(jwtTokenUtil.generateToken(user)).thenReturn("newJwtToken");
        when(jwtTokenUtil.generateRefreshToken(user)).thenReturn("newRefreshToken");

        assertThat(authService.resetPassword("resetToken", "newPassword")).contains(new AuthResponse("newJwtToken", "newRefreshToken", "user", "Test user"));

        InOrder inOrder = inOrder(userService, jwtTokenUtil);
        inOrder.verify(userService).updatePassword("user", "newPassword");
        inOrder.verify(jwtTokenUtil).generateToken(user);
        inOrder.verify(jwtTokenUtil).generateRefreshToken(user);
    }

    @Test
    void resetPasswordShouldRejectATokenThatIsNotAccepted() {
        when(tokenVerifier.verify("resetToken", TokenType.PASSWORD_RESET)).thenReturn(Optional.empty());

        assertThatExceptionOfType(AuthenticationException.class).isThrownBy(() -> authService.resetPassword("resetToken", "newPassword"));
        verifyNoInteractions(userService);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void logoutShouldReportWhetherTheTokensWereRevoked(boolean revoked) {
        when(userService.revokeTokens("user")).thenReturn(revoked ? Optional.of(createTestUser("user")) : Optional.empty());

        assertThat(authService.logout("user")).isEqualTo(revoked);
    }

    private User createTestUser(String username) {
        return User.builder()
                .username(username)
                .passwordHash("hashedPassword")
                .email(username + "@example.com")
                .displayName("Test " + username)
                .created(OffsetDateTime.now())
                .roles(List.of("USER"))
                .userToken(UUID.randomUUID())
                .build();
    }
}
