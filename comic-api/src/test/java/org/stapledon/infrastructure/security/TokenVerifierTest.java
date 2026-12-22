package org.stapledon.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.stapledon.api.dto.user.User;
import org.stapledon.core.user.service.UserService;
import org.stapledon.infrastructure.config.properties.JwtProperties;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TokenVerifierTest {

    @Mock private UserService userService;

    private final JwtTokenUtil jwtTokenUtil = new JwtTokenUtil(JwtProperties.builder()
            .secret("testSecretKeyWithAtLeast32Characters0123456789").expiration(900_000).refreshExpiration(900_000).build());
    private final User user = User.builder().username("testuser").build();

    private TokenVerifier verifier;

    @BeforeEach
    void setUp() {
        verifier = new TokenVerifier(jwtTokenUtil, userService);
    }

    @Test
    void acceptsATokenOfAUserWithNoCutoff() {
        when(userService.getUser("testuser")).thenReturn(Optional.of(user));

        assertThat(verifier.verify(jwtTokenUtil.generateToken(user), TokenType.ACCESS)).containsSame(user);
    }

    @ParameterizedTest
    // 999999 ns is still the same millisecond, which is all the token records
    @CsvSource({"-1000000, true", "0, true", "999999, true", "1000000, false", "1000000000, false"})
    void comparesTheIssueTimeWithTheCutoffToTheMillisecond(long cutoffNanosAfterIssue, boolean accepted) {
        String token = jwtTokenUtil.generateToken(user);
        OffsetDateTime issuedAt = jwtTokenUtil.parse(token, TokenType.ACCESS).issuedAt().atOffset(ZoneOffset.UTC);
        user.setTokensInvalidatedBefore(issuedAt.plus(Duration.ofNanos(cutoffNanosAfterIssue)));
        when(userService.getUser("testuser")).thenReturn(Optional.of(user));

        assertThat(verifier.verify(token, TokenType.ACCESS).isPresent()).isEqualTo(accepted);
    }

    @Test
    void rejectsATokenOfADeletedUser() {
        when(userService.getUser("testuser")).thenReturn(Optional.empty());

        assertThat(verifier.verify(jwtTokenUtil.generateToken(user), TokenType.ACCESS)).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "not-a-token"})
    void rejectsWhatIsNotAToken(String token) {
        assertThat(verifier.verify(token, TokenType.ACCESS)).isEmpty();

        verifyNoInteractions(userService);
    }
}
