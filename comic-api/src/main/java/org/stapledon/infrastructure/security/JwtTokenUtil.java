package org.stapledon.infrastructure.security;

import org.springframework.stereotype.Component;
import org.stapledon.api.dto.user.User;
import org.stapledon.infrastructure.config.properties.JwtProperties;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import javax.crypto.SecretKey;
import lombok.RequiredArgsConstructor;

/**
 * Issues and reads signed tokens. {@link TokenVerifier} decides whether a token is still good for its user.
 */
@Component
@RequiredArgsConstructor
public class JwtTokenUtil {

    // The standard iat claim only has whole seconds, too coarse to order a token against a logout in the same second
    private static final String ISSUED_AT_MILLIS_CLAIM = "iatMs";
    private static final Duration PASSWORD_RESET_LIFETIME = Duration.ofMinutes(15);
    private static final String TYPE_CLAIM = "type";

    private final JwtProperties jwtProperties;

    /**
     * Generate an access token for a user.
     */
    public String generateToken(User user) {
        return generate(user.getUsername(), TokenType.ACCESS, Duration.ofMillis(jwtProperties.getExpiration()));
    }

    /**
     * Generate a refresh token for a user.
     */
    public String generateRefreshToken(User user) {
        return generate(user.getUsername(), TokenType.REFRESH, Duration.ofMillis(jwtProperties.getRefreshExpiration()));
    }

    /**
     * Generate a short-lived password reset token.
     */
    public String generatePasswordResetToken(String username) {
        return generate(username, TokenType.PASSWORD_RESET, PASSWORD_RESET_LIFETIME);
    }

    /**
     * Read a token of the given type.
     *
     * @throws JwtException if it is malformed, badly signed, expired, of another type, or lacks a claim
     */
    public TokenDetails parse(String token, TokenType type) {
        Claims claims = Jwts.parser()
                .verifyWith(getSigningKey())
                .require(TYPE_CLAIM, type.name())
                .build()
                .parseSignedClaims(token)
                .getPayload();
        String username = Optional.ofNullable(claims.getSubject())
                .orElseThrow(() -> new MalformedJwtException("Token has no subject"));
        Instant issuedAt = Optional.ofNullable(claims.get(ISSUED_AT_MILLIS_CLAIM, Long.class))
                .map(Instant::ofEpochMilli)
                .orElseThrow(() -> new MalformedJwtException("Token has no issue time"));
        return new TokenDetails(username, issuedAt);
    }

    private String generate(String username, TokenType type, Duration lifetime) {
        Instant now = Instant.now();
        return Jwts.builder()
                .claim(TYPE_CLAIM, type.name())
                .claim(ISSUED_AT_MILLIS_CLAIM, now.toEpochMilli())
                .subject(username)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(lifetime)))
                .signWith(getSigningKey())
                .compact();
    }

    private SecretKey getSigningKey() {
        byte[] keyBytes = jwtProperties.getSecret().getBytes(StandardCharsets.UTF_8);
        return Keys.hmacShaKeyFor(keyBytes);
    }


    /**
     * Who a token was issued to, and when, to the millisecond.
     */
    public record TokenDetails(String username, Instant issuedAt) {
    }
}
