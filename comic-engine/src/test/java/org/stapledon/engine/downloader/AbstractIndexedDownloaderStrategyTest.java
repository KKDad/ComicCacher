package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.jsoup.HttpStatusException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripImageData;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
@DisplayName("AbstractIndexedDownloaderStrategy")
class AbstractIndexedDownloaderStrategyTest {

    @Mock
    private InspectorService webInspector;

    @Mock
    private ValidationService imageValidationService;

    @Mock
    private UserAgentService userAgentService;

    @Mock
    private SourceThrottleService throttleService;

    private TestIndexedStrategy strategy;
    private Comic comic;

    @BeforeEach
    void setUp() {
        strategy = new TestIndexedStrategy(webInspector, imageValidationService, userAgentService, throttleService);
        comic = new Comic();
        comic.setId(1);
        comic.setName("Freefall");
    }

    @Test
    @DisplayName("passes every image of a strip on")
    void severalImages() {
        List<StripImageData> extras = List.of(new StripImageData(new byte[] {2}, null));
        strategy.serve(new byte[] {1}, extras);
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 700, 400, 1));

        ComicDownloadResult result = strategy.downloadStrip(comic, 5);

        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getStripNumber()).isEqualTo(5);
        assertThat(result.getExtraImages()).isEqualTo(extras);
    }

    @Test
    @DisplayName("a 429 on a strip backs the source off and reports RATE_LIMITED")
    void rateLimitedStrip() {
        strategy.failWith(RateLimitedException.of("https://example.com/strip", "12"));
        when(throttleService.backOff(eq("indexed-source"), anyInt(), any())).thenReturn(Duration.ofSeconds(12));

        ComicDownloadResult result = strategy.downloadStrip(comic, 42);

        assertThat(result.isRateLimited()).isTrue();
        verify(throttleService).backOff("indexed-source", 1, Optional.of(Duration.ofSeconds(12)));
    }

    @Test
    @DisplayName("a 429 raised as a plain HTTP error is also RATE_LIMITED")
    void httpStatus429Strip() {
        strategy.failWith(new HttpStatusException("HTTP error fetching URL", 429, "https://example.com/strip"));
        when(throttleService.backOff(eq("indexed-source"), anyInt(), any())).thenReturn(Duration.ofSeconds(30));

        ComicDownloadResult result = strategy.downloadStrip(comic, 42);

        assertThat(result.isRateLimited()).isTrue();
        verify(throttleService).backOff("indexed-source", 1, Optional.empty());
    }

    @Test
    @DisplayName("a 403 on a strip is BLOCKED, with no back-off")
    void blockedStrip() {
        strategy.failWith(new HttpStatusException("HTTP error fetching URL", 403, "https://example.com/strip"));

        ComicDownloadResult result = strategy.downloadStrip(comic, 42);

        assertThat(result.isBlocked()).isTrue();
        assertThat(result.getHttpStatus()).isEqualTo(403);
        verify(throttleService, never()).backOff(any(), anyInt(), any());
    }

    @Test
    @DisplayName("a 404 on a strip is UNAVAILABLE, with no back-off")
    void missingStrip() {
        strategy.failWith(new HttpStatusException("HTTP error fetching URL", 404, "https://example.com/strip"));

        ComicDownloadResult result = strategy.downloadStrip(comic, 42);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        verify(throttleService, never()).backOff(any(), anyInt(), any());
    }

    @Test
    @DisplayName("any other exception is ERROR")
    void otherError() {
        strategy.failWith(new IllegalStateException("parse failed"));

        ComicDownloadResult result = strategy.downloadStrip(comic, 42);

        assertThat(result.isSuccessful()).isFalse();
        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    static Stream<Arguments> failureMessages() {
        return Stream.of(
                arguments(new HttpStatusException("HTTP error fetching URL", 410, "https://example.com/strip"), "Strip #42 for Freefall not found at source (HTTP 410)"),
                arguments(new AbstractIndexedDownloaderStrategy.StripUnavailableException("interactive"), "Strip #42 for Freefall is unavailable: interactive"),
                arguments(new HttpStatusException("Oops", 503, "https://example.com/strip"),
                        "Error downloading strip #42 for Freefall (HTTP 503): Oops. Status=503, URL=[https://example.com/strip]"),
                arguments(new IllegalStateException("parse failed"), "Error downloading strip #42 for Freefall: parse failed"));
    }

    @ParameterizedTest
    @MethodSource("failureMessages")
    void saysWhichStripFailedAndWhy(Exception failure, String expected) {
        strategy.failWith(failure);

        assertThat(strategy.downloadStrip(comic, 42).getErrorMessage()).isEqualTo(expected);
    }

    private static final class TestIndexedStrategy extends AbstractIndexedDownloaderStrategy {
        private Exception failure;
        private byte[] image;
        private List<StripImageData> extraImages;

        TestIndexedStrategy(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService) {
            super("indexed-source", webInspector, imageValidationService, userAgentService, throttleService, Clock.systemDefaultZone());
        }

        void failWith(Exception failure) {
            this.failure = failure;
        }

        void serve(byte[] image, List<StripImageData> extraImages) {
            this.image = image;
            this.extraImages = extraImages;
        }

        @Override
        protected IndexedStripData fetchLatestStrip(Comic comic) throws Exception {
            throw failure;
        }

        @Override
        protected IndexedStripData fetchStrip(Comic comic, int stripNumber) throws Exception {
            if (failure != null) {
                throw failure;
            }
            return new IndexedStripData(image, LocalDate.of(2026, 1, 1), stripNumber, null, extraImages);
        }

        @Override
        protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) {
            return new byte[0];
        }
    }
}
