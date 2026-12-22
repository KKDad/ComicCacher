package org.stapledon.infrastructure.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

/**
 * Settings for the login tokens. Refuses to start without a usable signing secret, rather than failing at the first login.
 */
@Getter
@ToString
@ConfigurationProperties(prefix = "jwt")
public class JwtProperties {

    /** HS256 needs a 256-bit key. */
    static final int MIN_SECRET_BYTES = 32;

    @ToString.Exclude
    private final String secret;
    private final long expiration;
    private final long refreshExpiration;

    @Builder
    public JwtProperties(String secret, long expiration, long refreshExpiration) {
        this.secret = Optional.ofNullable(secret)
                .filter(value -> value.getBytes(StandardCharsets.UTF_8).length >= MIN_SECRET_BYTES)
                .orElseThrow(() -> new IllegalStateException("jwt.secret must be at least " + MIN_SECRET_BYTES + " characters; set the JWT_SECRET environment variable"));
        this.expiration = expiration;
        this.refreshExpiration = refreshExpiration;
    }
}
