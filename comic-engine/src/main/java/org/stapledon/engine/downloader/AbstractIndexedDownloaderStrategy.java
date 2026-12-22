package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.LocalDate;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Abstract base class for strip-number-based (indexed) comic downloader strategies.
 * Provides the template methods for downloadLatestStrip and downloadStrip that handle
 * validation and error handling.
 */
@Slf4j
@ToString(callSuper = true)
public abstract class AbstractIndexedDownloaderStrategy extends AbstractComicDownloaderStrategy
        implements IndexedComicDownloaderStrategy {

    private final Clock clock;

    /**
     * Creates a new indexed downloader strategy for the specified source.
     */
    protected AbstractIndexedDownloaderStrategy(String source,
            InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            Clock clock) {
        super(source, webInspector, imageValidationService, userAgentService, throttleService);
        this.clock = clock;
    }

    /**
     * Data returned by concrete strategies after fetching an indexed strip: the image and text (as in {@link DownloadedStrip}), plus the date
     * and strip number discovered from the page.
     */
    protected record IndexedStripData(byte[] imageData, LocalDate actualDate,
            int stripNumber, StripText text) {

        /**
         * A null {@code text} becomes {@link StripText#NONE}.
         */
        public IndexedStripData {
            text = StripText.orNone(text);
        }
    }

    /**
     * Thrown by a fetch when the source has the strip but nothing to download (an interactive strip, say). Reported as unavailable, like a 404.
     */
    protected static final class StripUnavailableException extends Exception {

        private static final long serialVersionUID = 1L;

        public StripUnavailableException(String message) {
            super(message);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ComicDownloadResult downloadLatestStrip(ComicItem comic) {
        try {
            throttleService.await(getSource());
            IndexedStripData data = fetchLatestStrip(comic);
            return buildSuccessResult(comic, data);
        } catch (Exception e) {
            return failureFor(buildRequest(comic, LocalDate.now(clock)), "latest strip for " + comic.getName(), e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ComicDownloadResult downloadStrip(ComicItem comic, int stripNumber) {
        try {
            throttleService.await(getSource());
            IndexedStripData data = fetchStrip(comic, stripNumber);
            return buildSuccessResult(comic, data);
        } catch (Exception e) {
            return failureFor(buildRequest(comic, LocalDate.now(clock)), "strip #" + stripNumber + " for " + comic.getName(), e);
        }
    }

    private ComicDownloadResult buildSuccessResult(ComicItem comic, IndexedStripData data) {
        // Validate image integrity using shared helper
        ImageValidationResult validation = validateImage(data.imageData(),
                comic.getName(), "strip #" + data.stripNumber());
        if (validation == null || !validation.isValid()) {
            String detail = validation != null ? validation.getErrorMessage() : "empty data";
            ComicDownloadRequest request = buildRequest(comic, data.actualDate());
            return ComicDownloadResult.failure(request,
                    String.format("Invalid image for strip #%d: %s", data.stripNumber(), detail), FailureKind.UNAVAILABLE);
        }

        ComicDownloadRequest request = buildRequest(comic, data.actualDate());
        return ComicDownloadResult.successWithMetadata(request, data.imageData(),
                data.actualDate(), data.stripNumber(), data.text());
    }

    /**
     * Builds a download request from a comic and date.
     */
    protected ComicDownloadRequest buildRequest(ComicItem comic, LocalDate date) {
        if (date == null) {
            log.warn("actualDate is null for comic '{}', defaulting to today", comic.getName());
        }
        return ComicDownloadRequest.builder()
                .comicId(comic.getId())
                .comicName(comic.getName())
                .source(getSource())
                .sourceIdentifier(comic.getSourceIdentifier())
                .date(date != null ? date : LocalDate.now(clock))
                .build();
    }

    /**
     * Fetches the latest strip from the source.
     * Concrete strategies implement this to handle source-specific page fetching and parsing.
     *
     * @throws Exception If an error occurs during fetching
     */
    protected abstract IndexedStripData fetchLatestStrip(ComicItem comic) throws Exception;

    /**
     * Fetches a specific strip by number from the source.
     * Concrete strategies implement this to handle source-specific page fetching and parsing.
     *
     * @throws Exception If an error occurs during fetching
     */
    protected abstract IndexedStripData fetchStrip(ComicItem comic, int stripNumber) throws Exception;
}
