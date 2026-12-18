package org.stapledon.infrastructure.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

@ExtendWith(MockitoExtension.class)
@DisplayName("BatchLogPathDiscriminator")
class BatchLogPathDiscriminatorTest {

    @Mock
    private ILoggingEvent event;

    private BatchLogPathDiscriminator discriminator;

    @BeforeEach
    void setUp() {
        discriminator = new BatchLogPathDiscriminator();
        discriminator.setContext(new LoggerContext());
        discriminator.setKey("batchLogPath");
        discriminator.setDefaultValue("NONE");
        discriminator.start();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "LogVerificationJob/LogVerificationJob-20261218-87d76e86",
        "ComicDownloadJob/ComicDownloadJob-20260101-0a1b2c3d",
        "Avatar_Backfill-Job/Avatar_Backfill-Job-20260101-ffffffff.v2"})
    @DisplayName("should keep a {jobName}/{fileName} value")
    void shouldKeepValidPath(String path) {
        when(event.getMDCPropertyMap()).thenReturn(Map.of("batchLogPath", path));

        assertThat(discriminator.getDiscriminatingValue(event)).isEqualTo(path);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "", "NoSlash", "/abs", "Job/", "Job/../../etc/passwd", "../Job/file", "Job/..", "Job/a..b",
        "a/b/c", "Job\\file", "Job/fi le", "Job/${env}", "Job/file%n", "Job/file|x"})
    @DisplayName("should fall back to the default for anything else")
    void shouldRejectUnsafePath(String path) {
        when(event.getMDCPropertyMap()).thenReturn(Map.of("batchLogPath", path));

        assertThat(discriminator.getDiscriminatingValue(event)).isEqualTo("NONE");
    }

    @Test
    @DisplayName("should fall back to the default when the key is absent")
    void shouldUseDefaultWhenAbsent() {
        when(event.getMDCPropertyMap()).thenReturn(Map.of());

        assertThat(discriminator.getDiscriminatingValue(event)).isEqualTo("NONE");
    }

    @Test
    @DisplayName("should not start without a key")
    void shouldNotStartWithoutKey() {
        BatchLogPathDiscriminator unconfigured = new BatchLogPathDiscriminator();
        unconfigured.setContext(new LoggerContext());
        unconfigured.setDefaultValue("NONE");
        unconfigured.start();

        assertThat(unconfigured.isStarted()).isFalse();
        assertThat(discriminator.isStarted()).isTrue();
        assertThat(discriminator.getKey()).isEqualTo("batchLogPath");
    }
}
