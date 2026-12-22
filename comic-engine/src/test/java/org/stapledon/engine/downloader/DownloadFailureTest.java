package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import org.jsoup.HttpStatusException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.util.Optional;
import java.util.stream.Stream;

import org.stapledon.common.dto.ComicDownloadResult.FailureKind;

class DownloadFailureTest {

    static Stream<Arguments> failures() {
        return Stream.of(
                arguments(new RateLimitedException("https://example.com/strip", Optional.empty()), FailureKind.RATE_LIMITED, 429),
                arguments(http(429), FailureKind.RATE_LIMITED, 429),
                arguments(http(403), FailureKind.BLOCKED, 403),
                arguments(http(404), FailureKind.UNAVAILABLE, 404),
                arguments(http(410), FailureKind.UNAVAILABLE, 410),
                arguments(new AbstractIndexedDownloaderStrategy.StripUnavailableException("interactive"), FailureKind.UNAVAILABLE, null),
                arguments(http(301), FailureKind.ERROR, 301),
                arguments(http(503), FailureKind.ERROR, 503),
                arguments(new IOException("connection reset"), FailureKind.ERROR, null),
                arguments(new IllegalStateException("parse failed"), FailureKind.ERROR, null));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void classifiesAFailedRequest(Exception failure, FailureKind kind, Integer httpStatus) {
        assertThat(DownloadFailure.of(failure)).isEqualTo(new DownloadFailure(kind, httpStatus));
    }

    private static HttpStatusException http(int status) {
        return new HttpStatusException("HTTP error fetching URL", status, "https://example.com/strip");
    }
}
