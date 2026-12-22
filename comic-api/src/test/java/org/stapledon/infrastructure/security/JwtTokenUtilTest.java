package org.stapledon.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.stapledon.api.dto.user.User;
import org.stapledon.infrastructure.config.properties.JwtProperties;
import org.stapledon.infrastructure.security.JwtTokenUtil.TokenDetails;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

class JwtTokenUtilTest {

    private static final String SECRET = "testSecretKeyWithAtLeast32Characters0123456789";
    private static final User USER = User.builder().username("testuser").build();

    private final JwtTokenUtil jwtTokenUtil = tokenUtil(SECRET, 900_000);

    @ParameterizedTest
    @EnumSource
    void readsBackATokenOfItsOwnType(TokenType type) {
        TokenDetails details = jwtTokenUtil.parse(generate(jwtTokenUtil, type), type);

        assertThat(details.username()).isEqualTo("testuser");
        assertThat(details.issuedAt()).isCloseTo(Instant.now(), within(10, ChronoUnit.SECONDS));
    }

    @ParameterizedTest
    @EnumSource
    void rejectsATokenOfAnyOtherType(TokenType type) {
        String token = generate(jwtTokenUtil, type);

        for (TokenType other : TokenType.values()) {
            if (other != type) {
                assertThatThrownBy(() -> jwtTokenUtil.parse(token, other)).isInstanceOf(JwtException.class);
            }
        }
    }

    @Test
    void rejectsAnExpiredToken() {
        String token = tokenUtil(SECRET, -60_000).generateToken(USER);

        assertThatThrownBy(() -> jwtTokenUtil.parse(token, TokenType.ACCESS)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void rejectsATokenSignedWithAnotherSecret() {
        String token = tokenUtil("another" + SECRET, 900_000).generateToken(USER);

        assertThatThrownBy(() -> jwtTokenUtil.parse(token, TokenType.ACCESS)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsATokenWithoutAnIssueTimeOrType() {
        var signed = Jwts.builder().subject("testuser").signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)));
        String withoutType = signed.compact();
        String withoutIssueTime = signed.claim("type", "ACCESS").compact();

        assertThatThrownBy(() -> jwtTokenUtil.parse(withoutType, TokenType.ACCESS)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtTokenUtil.parse(withoutIssueTime, TokenType.ACCESS)).isInstanceOf(JwtException.class);
    }

    private static String generate(JwtTokenUtil tokenUtil, TokenType type) {
        return switch (type) {
            case ACCESS -> tokenUtil.generateToken(USER);
            case PASSWORD_RESET -> tokenUtil.generatePasswordResetToken(USER.getUsername());
            case REFRESH -> tokenUtil.generateRefreshToken(USER);
        };
    }

    private static JwtTokenUtil tokenUtil(String secret, long expiration) {
        return new JwtTokenUtil(JwtProperties.builder().secret(secret).expiration(expiration).refreshExpiration(86_400_000).build());
    }
}
