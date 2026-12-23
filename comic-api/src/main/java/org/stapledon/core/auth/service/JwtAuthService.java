package org.stapledon.core.auth.service;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.stapledon.api.dto.auth.AuthRequest;
import org.stapledon.api.dto.auth.AuthResponse;
import org.stapledon.api.dto.user.User;
import org.stapledon.api.dto.user.UserRegistrationDto;
import org.stapledon.api.exception.AccountRuleException;
import org.stapledon.common.util.LogContext;
import org.stapledon.core.auth.model.AuthenticationException;
import org.stapledon.core.mail.service.MailService;
import org.stapledon.core.preference.service.PreferenceService;
import org.stapledon.core.user.service.UserService;
import org.stapledon.infrastructure.security.JwtTokenUtil;
import org.stapledon.infrastructure.security.TokenType;
import org.stapledon.infrastructure.security.TokenVerifier;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@ToString
@Service
@RequiredArgsConstructor
public class JwtAuthService implements AuthService {

    private final UserService userService;
    private final JwtTokenUtil jwtTokenUtil;
    private final MailService mailService;
    private final PreferenceService preferenceService;
    private final TokenVerifier tokenVerifier;

    @Override
    public Optional<AuthResponse> register(UserRegistrationDto registrationDto) {
        log.info("Registering new user: {}", registrationDto.getUsername());
        if (userService.existsByUsername(registrationDto.getUsername())) {
            throw new AccountRuleException("That username is taken. Choose another.");
        }
        if (userService.isEmailTaken(registrationDto.getEmail(), registrationDto.getUsername())) {
            throw new AccountRuleException("That email address already has an account. Sign in, or reset its password.");
        }

        Optional<User> userOpt = userService.registerUser(registrationDto);

        if (userOpt.isEmpty()) {
            log.warn("User registration failed: {}", registrationDto.getUsername());
            return Optional.empty();
        }

        // An account deleted before 2.7.4 left its favorites and reading positions behind
        preferenceService.forgetUser(registrationDto.getUsername());
        return userOpt.map(this::issueTokens);
    }

    @Override
    public Optional<AuthResponse> login(AuthRequest authRequest) {
        log.info("User login: {}", authRequest.username());

        Optional<User> userOpt = userService.authenticateUser(authRequest.username(), authRequest.password());

        if (userOpt.isEmpty()) {
            log.warn("Authentication failed for user: {}", authRequest.username());
            throw new BadCredentialsException("Invalid username or password");
        }

        User user = userOpt.get();
        log.info("Login succeeded for user: {}", user.getUsername());
        return Optional.of(issueTokens(user));
    }

    @Override
    public Optional<AuthResponse> refreshToken(String refreshToken) {
        return tokenVerifier.verify(refreshToken, TokenType.REFRESH)
                .map(this::issueTokens);
    }

    @Override
    public boolean logout(String username) {
        return userService.revokeTokens(username).isPresent();
    }

    @Override
    public void forgotPassword(String email) {
        log.info("Password reset requested for {}", LogContext.maskEmail(email));

        // Always return silently to prevent email enumeration
        Optional<User> userOpt = userService.findByEmail(email);
        if (userOpt.isEmpty()) {
            log.debug("No user found for {}", LogContext.maskEmail(email));
            return;
        }

        User user = userOpt.get();
        log.info("Sending password reset email to user {}", user.getUsername());
        String resetToken = jwtTokenUtil.generatePasswordResetToken(user.getUsername());
        mailService.sendPasswordResetEmail(email, resetToken);
    }

    @Override
    public Optional<AuthResponse> resetPassword(String token, String newPassword) {
        User user = tokenVerifier.verify(token, TokenType.PASSWORD_RESET)
                .orElseThrow(() -> new AuthenticationException("Invalid or expired password reset token"));
        log.info("Resetting password for user: {}", user.getUsername());

        // The new tokens are issued after the cutoff that the password change sets
        return userService.updatePassword(user.getUsername(), newPassword)
                .map(this::issueTokens);
    }

    private AuthResponse issueTokens(User user) {
        return new AuthResponse(
                jwtTokenUtil.generateToken(user),
                jwtTokenUtil.generateRefreshToken(user),
                user.getUsername(),
                user.getDisplayName());
    }
}
