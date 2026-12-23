package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Abstract base class for date-based comic downloader strategies.
 * Provides the downloadStrip template method that handles throttling, HTTP 429 retries, validation and error handling.
 */
@Slf4j
@ToString(callSuper = true)
public abstract class AbstractDailyDownloaderStrategy extends AbstractComicDownloaderStrategy
        implements DailyComicDownloaderStrategy {

    /**
     * Creates a new daily downloader strategy for the specified source.
     */
    protected AbstractDailyDownloaderStrategy(String source,
            InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService) {
        super(source, webInspector, imageValidationService, userAgentService, throttleService);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ComicDownloadResult downloadStrip(ComicDownloadRequest request) {
        String what = String.format("comic %s for date %s", request.getComicName(), request.getDate());
        int maxAttempts = throttleService.maxAttempts(getSource());
        try {
            DownloadedStrip strip = RateLimitRetries.send(throttleService, getSource(), what, request.isFailFastOnRateLimit() ? 1 : maxAttempts, () -> {
                log.info("Downloading {} from {}", what, getSource());
                return fetchStrip(request);
            });
            return toResult(request, strip);
        } catch (RateLimitedException e) {
            if (request.isFailFastOnRateLimit()) {
                // Still slows the whole source down, but the caller decides when to try again
                return failureFor(request, what, e);
            }
            String errorMessage = String.format("Rate limited (HTTP 429) downloading %s after %d attempt(s): %s", what, maxAttempts, e.getMessage());
            log.error(errorMessage);
            return ComicDownloadResult.failure(request, errorMessage, FailureKind.RATE_LIMITED, RateLimitedException.HTTP_TOO_MANY_REQUESTS);
        } catch (Exception e) {
            return failureFor(request, what, e);
        }
    }

    private ComicDownloadResult toResult(ComicDownloadRequest request, DownloadedStrip strip) {
        byte[] imageData = strip != null ? strip.imageData() : null;
        if (imageData == null || imageData.length == 0) {
            String errorMessage = String.format("Downloaded image data is empty for %s on %s", request.getComicName(), request.getDate());
            if (strip != null) {
                // Without a strip, fetchStrip has said why
                log.warn(errorMessage);
            }
            return ComicDownloadResult.failure(request, errorMessage, FailureKind.UNAVAILABLE);
        }

        // Validate image integrity using shared helper
        ImageValidationResult validation = validateImage(imageData, request.getComicName(), request.getDate().toString());
        if (validation == null || !validation.isValid()) {
            String detail = validation != null ? validation.getErrorMessage() : "unknown";
            return ComicDownloadResult.failure(request,
                    String.format("Invalid image for %s on %s: %s", request.getComicName(), request.getDate(), detail), FailureKind.UNAVAILABLE);
        }

        return ComicDownloadResult.success(request, imageData, strip.text());
    }

    /**
     * Downloads the strip for the request's date from the source: its image, plus any transcript or alt text the page gives
     * ({@link DownloadedStrip#imageOnly} when it gives none). Returns null when the source has no strip for the date, after logging it.
     *
     * @throws Exception If an error occurs during download
     */
    protected abstract DownloadedStrip fetchStrip(ComicDownloadRequest request) throws Exception;
}
