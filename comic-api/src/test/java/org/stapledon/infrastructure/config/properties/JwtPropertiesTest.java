package org.stapledon.infrastructure.config.properties;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class JwtPropertiesTest {

    private static final String VALID_SECRET = "x".repeat(JwtProperties.MIN_SECRET_BYTES);

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class)
            .withPropertyValues("jwt.expiration=1000", "jwt.refresh-expiration=2000");

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "too-short", "thirty-one-characters-long-key!"})
    void refusesToStartWithoutAUsableSecret(String secret) {
        runner.withPropertyValues("jwt.secret=" + secret).run(context -> assertThat(context).getFailure()
                .rootCause().hasMessageContaining("JWT_SECRET"));
    }

    @Test
    void refusesToStartWhenTheSecretIsMissing() {
        runner.run(context -> assertThat(context).getFailure().rootCause().hasMessageContaining("JWT_SECRET"));
    }

    @Test
    void bindsAUsableSecretAndKeepsItOutOfToString() {
        runner.withPropertyValues("jwt.secret=" + VALID_SECRET).run(context -> {
            JwtProperties properties = context.getBean(JwtProperties.class);
            assertThat(properties.getSecret()).isEqualTo(VALID_SECRET);
            assertThat(properties.getExpiration()).isEqualTo(1000);
            assertThat(properties.getRefreshExpiration()).isEqualTo(2000);
            assertThat(properties.toString()).doesNotContain(VALID_SECRET);
        });
    }

    @EnableConfigurationProperties(JwtProperties.class)
    static class Config {
    }
}
