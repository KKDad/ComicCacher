package org.stapledon.infrastructure.security;

import org.springframework.stereotype.Component;
import org.stapledon.api.dto.user.User;
import org.stapledon.core.user.service.UserService;
import org.stapledon.infrastructure.security.JwtTokenUtil.TokenDetails;

import io.jsonwebtoken.JwtException;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * The one place that decides whether a token is accepted, for access, refresh and password reset tokens alike.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TokenVerifier {

    private final JwtTokenUtil jwtTokenUtil;
    private final UserService userService;

    /**
     * The stored user a token was issued to. Empty when the token is invalid, expired, of another type or revoked, or the account is gone.
     */
    public Optional<User> verify(String token, TokenType type) {
        TokenDetails details;
        try {
            details = jwtTokenUtil.parse(token, type);
        } catch (JwtException | IllegalArgumentException e) {
            // Routine, so one line without a stack trace. The parser throws IllegalArgumentException for an empty token
            log.warn("{} token rejected: {}: {}", type, e.getClass().getSimpleName(), e.getMessage());
            return Optional.empty();
        }

        Optional<User> user = userService.getUser(details.username());
        if (user.isEmpty()) {
            log.warn("{} token rejected: no such user: {}", type, details.username());
            return Optional.empty();
        }
        if (isRevoked(details, user.get())) {
            log.warn("{} token rejected: issued before the cutoff of user {}", type, details.username());
            return Optional.empty();
        }
        return user;
    }

    // Compared in milliseconds, the precision of the token's issue time, so a token issued right after the cutoff is accepted
    private static boolean isRevoked(TokenDetails details, User user) {
        return Optional.ofNullable(user.getTokensInvalidatedBefore())
                .map(cutoff -> cutoff.toInstant().truncatedTo(ChronoUnit.MILLIS))
                .filter(details.issuedAt()::isBefore)
                .isPresent();
    }
}
