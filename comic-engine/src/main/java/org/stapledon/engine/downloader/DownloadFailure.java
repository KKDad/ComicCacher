package org.stapledon.engine.downloader;

import org.jsoup.HttpStatusException;

import java.net.HttpURLConnection;

import org.stapledon.common.dto.ComicDownloadResult.FailureKind;

/**
 * What a failed request to a source means. This is the only place an exception or HTTP status becomes a {@link FailureKind}: 429 is rate limited,
 * 403 blocked, 404, 410 and {@link AbstractIndexedDownloaderStrategy.StripUnavailableException} unavailable, and anything else an error.
 * {@code httpStatus} is what the source answered, or null when the failure wasn't an HTTP error.
 */
public record DownloadFailure(FailureKind kind, Integer httpStatus) {

    /**
     * Classifies a failed request.
     */
    public static DownloadFailure of(Throwable e) {
        return switch (e) {
            case RateLimitedException _ -> ofStatus(RateLimitedException.HTTP_TOO_MANY_REQUESTS);
            // Jsoup's own get() reports every error status this way, 429 included
            case HttpStatusException http -> ofStatus(http.getStatusCode());
            case AbstractIndexedDownloaderStrategy.StripUnavailableException _ -> new DownloadFailure(FailureKind.UNAVAILABLE, null);
            default -> new DownloadFailure(FailureKind.ERROR, null);
        };
    }

    private static DownloadFailure ofStatus(int status) {
        FailureKind kind = switch (status) {
            case RateLimitedException.HTTP_TOO_MANY_REQUESTS -> FailureKind.RATE_LIMITED;
            case HttpURLConnection.HTTP_FORBIDDEN -> FailureKind.BLOCKED;
            case HttpURLConnection.HTTP_NOT_FOUND, HttpURLConnection.HTTP_GONE -> FailureKind.UNAVAILABLE;
            default -> FailureKind.ERROR;
        };
        return new DownloadFailure(kind, status);
    }
}
