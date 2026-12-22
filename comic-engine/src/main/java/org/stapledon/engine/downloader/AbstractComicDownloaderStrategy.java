package org.stapledon.engine.downloader;

import lombok.Getter;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Connection;
import org.jsoup.HttpStatusException;
import org.jsoup.nodes.Document;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;


/**
 * Abstract base class for comic downloader strategies.
 * Provides common functionality and error handling for all downloaders.
 */
@Slf4j
@ToString
public abstract class AbstractComicDownloaderStrategy implements ComicDownloaderStrategy {

    private static final int HTTP_OK_MIN = 200;
    private static final int HTTP_OK_MAX = 299;

    @Getter
    private final String source;
    protected final InspectorService webInspector;
    protected final ValidationService imageValidationService;
    protected final UserAgentService userAgentService;
    protected final SourceThrottleService throttleService;

    /**
     * A strip as a source gave it: the image, and any transcript or alt text from the same page. Every strategy returns its strips in this
     * shape, so a source starts supplying text by filling in {@code text}, and the rest of the pipeline carries it without further changes.
     */
    protected record DownloadedStrip(byte[] imageData, StripText text) {

        /**
         * A null {@code text} becomes {@link StripText#NONE}.
         */
        public DownloadedStrip {
            text = StripText.orNone(text);
        }

        /**
         * A strip whose source gives no text with it, or null when there is no image (the strip isn't there).
         */
        public static DownloadedStrip imageOnly(byte[] imageData) {
            return imageData != null ? new DownloadedStrip(imageData, StripText.NONE) : null;
        }
    }

    /**
     * Creates a new downloader strategy for the specified source.
     */
    protected AbstractComicDownloaderStrategy(String source,
            InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService) {
        this.source = source;
        this.webInspector = webInspector;
        this.imageValidationService = imageValidationService;
        this.userAgentService = userAgentService;
        this.throttleService = throttleService;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<byte[]> downloadAvatar(int comicId, String comicName, String sourceIdentifier) {
        try {
            throttleService.await(source);
            log.debug("Downloading avatar for comic {} from {}", comicName, source);
            byte[] avatarData = downloadAvatarImage(comicId, comicName, sourceIdentifier);

            if (avatarData == null || avatarData.length == 0) {
                return Optional.empty();
            }

            // Validate avatar image
            ImageValidationResult validation = imageValidationService.validate(avatarData);
            if (!validation.isValid()) {
                log.warn("Invalid avatar image for {}: {}", comicName, validation.getErrorMessage());
                return Optional.empty();
            }

            log.debug("Validated {} avatar for {}: {}x{}",
                    validation.getFormat(), comicName,
                    validation.getWidth(), validation.getHeight());

            return Optional.of(avatarData);
        } catch (Exception e) {
            Integer status = DownloadFailure.of(e).httpStatus();
            if (status != null) {
                log.warn("Avatar download for comic {} from {} failed with HTTP {}: {}", comicName, source, status, e.getMessage());
            } else {
                log.error("Error downloading avatar for comic {} from {}", comicName, source, e);
            }
            return Optional.empty();
        }
    }

    /**
     * Validates downloaded image data and returns the validation result.
     * Utility method for subclasses to reuse validation logic.
     */
    protected ImageValidationResult validateImage(byte[] imageData, String comicName, String context) {
        if (imageData == null || imageData.length == 0) {
            log.error("Downloaded image data is empty for {} ({})", comicName, context);
            return null;
        }

        ImageValidationResult validation = imageValidationService.validate(imageData);
        if (!validation.isValid()) {
            log.error("Validation failed for {} ({}): {}", comicName, context, validation.getErrorMessage());
            return validation;
        }

        log.debug("Validated {} image for {} ({}): {}x{} ({} bytes)",
                validation.getFormat(), comicName, context,
                validation.getWidth(), validation.getHeight(), validation.getSizeInBytes());

        return validation;
    }

    /**
     * Turns a failed download into a result, logged at the level it deserves: an HTTP error or a strip the source doesn't have needs no stack trace,
     * anything else does. A 429 backs the whole source off; nothing is retried here. {@code what} names the strip, such as "strip #5 for Freefall".
     */
    protected ComicDownloadResult failureFor(ComicDownloadRequest request, String what, Exception e) {
        DownloadFailure failure = DownloadFailure.of(e);
        Integer status = failure.httpStatus();
        String errorMessage = switch (failure.kind()) {
            case RATE_LIMITED -> {
                Optional<Duration> retryAfter = e instanceof RateLimitedException rateLimited ? rateLimited.getRetryAfter() : Optional.empty();
                Duration backoff = throttleService.backOff(source, 1, retryAfter);
                yield String.format("Rate limited (HTTP 429) downloading %s (source backing off %ds): %s", what, backoff.toSeconds(), e.getMessage());
            }
            case BLOCKED -> String.format("Blocked (HTTP 403) downloading %s: %s", what, e.getMessage());
            case UNAVAILABLE -> status != null
                    ? String.format("%s not found at source (HTTP %d)", capitalize(what), status)
                    : String.format("%s is unavailable: %s", capitalize(what), e.getMessage());
            case ERROR -> String.format("Error downloading %s%s: %s", what, status != null ? " (HTTP " + status + ")" : "", e.getMessage());
        };
        if (failure.kind() == FailureKind.ERROR && status == null) {
            log.error(errorMessage, e);
        } else {
            log.warn(errorMessage);
        }
        return ComicDownloadResult.failure(request, errorMessage, failure.kind(), status);
    }

    private static String capitalize(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /**
     * Downloads binary image data from a URL with proper timeout and User-Agent.
     * All strategies should use this instead of raw {@code URL.openStream()}.
     *
     * @throws RateLimitedException if the server answers HTTP 429
     * @throws HttpStatusException for any other non-2xx answer, so callers can see the status
     */
    protected byte[] downloadImageData(String imageUrl) throws IOException {
        return downloadImage(imageUrl).data();
    }

    /**
     * An image and when the server says its file was last changed (its {@code Last-Modified} header), if it says.
     */
    protected record FetchedImage(byte[] data, Optional<Instant> lastModified) {
    }

    /**
     * Downloads an image like {@link #downloadImageData}, also returning its {@code Last-Modified} time, for sources whose pages carry no date.
     */
    protected FetchedImage downloadImage(String imageUrl) throws IOException {
        long start = System.nanoTime();
        HttpURLConnection conn = (HttpURLConnection) URI.create(imageUrl).toURL().openConnection();
        conn.setRequestProperty("User-Agent", userAgentService.getUserAgent(source));
        conn.setConnectTimeout(DownloaderConstants.DEFAULT_TIMEOUT);
        conn.setReadTimeout(DownloaderConstants.DEFAULT_TIMEOUT);
        int status = -1;
        int bytes = -1;
        try {
            status = conn.getResponseCode();
            if (status == RateLimitedException.HTTP_TOO_MANY_REQUESTS) {
                throw RateLimitedException.of(imageUrl, conn.getHeaderField("Retry-After"));
            }
            if (status >= HttpURLConnection.HTTP_MULT_CHOICE && status < HttpURLConnection.HTTP_BAD_REQUEST) {
                // HttpURLConnection never follows a redirect to another scheme (http -> https), so name the target:
                // a source that moved is then a one-line fix instead of a bare 301
                throw new HttpStatusException("HTTP error fetching image (redirects to " + conn.getHeaderField("Location") + ", not followed)",
                        status, imageUrl);
            }
            if (status < HTTP_OK_MIN || status > HTTP_OK_MAX) {
                throw new HttpStatusException("HTTP error fetching image", status, imageUrl);
            }
            try (InputStream in = conn.getInputStream()) {
                byte[] data = in.readAllBytes();
                bytes = data.length;
                long modified = conn.getLastModified();
                return new FetchedImage(data, modified > 0 ? Optional.of(Instant.ofEpochMilli(modified)) : Optional.empty());
            }
        } finally {
            conn.disconnect();
            log.debug("GET {} [{}] -> HTTP {}, {} bytes in {}ms", imageUrl, source, status, bytes, (System.nanoTime() - start) / 1_000_000);
        }
    }

    /**
     * Runs a Jsoup GET, logging the URL, outcome and time at DEBUG. Non-2xx answers still throw Jsoup's {@link HttpStatusException}.
     */
    protected Document getPage(Connection connection) throws IOException {
        long start = System.nanoTime();
        String url = connection.request().url().toExternalForm();
        try {
            Document document = connection.get();
            log.debug("GET {} [{}] -> OK in {}ms", url, source, (System.nanoTime() - start) / 1_000_000);
            return document;
        } catch (HttpStatusException e) {
            log.debug("GET {} [{}] -> HTTP {} in {}ms", url, source, e.getStatusCode(), (System.nanoTime() - start) / 1_000_000);
            throw e;
        }
    }

    /**
     * Downloads the avatar image for a comic from the source.
     * This method must be implemented by concrete subclasses to handle source-specific logic.
     */
    protected abstract byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception;
}
