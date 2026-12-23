package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripImageData;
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
     * and strip number discovered from the page. {@code extraImages} are the images of a strip that has more than one, after the first.
     */
    protected record IndexedStripData(byte[] imageData, LocalDate actualDate,
            int stripNumber, StripText text, List<StripImageData> extraImages) {

        /**
         * A null {@code text} becomes {@link StripText#NONE}. A strip without a date is refused: filing it under any other day would be wrong.
         */
        public IndexedStripData {
            Optional.ofNullable(actualDate).orElseThrow(() -> new IllegalStateException("Strip #" + stripNumber + " has no readable date"));
            text = StripText.orNone(text);
        }

        /**
         * A strip of one image.
         */
        public IndexedStripData(byte[] imageData, LocalDate actualDate, int stripNumber, StripText text) {
            this(imageData, actualDate, stripNumber, text, List.of());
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
    public ComicDownloadResult downloadLatestStrip(Comic comic) {
        try {
            throttleService.await(getSource());
            IndexedStripData data = fetchLatestStrip(comic);
            return buildResult(buildRequest(comic, data.actualDate()), data);
        } catch (Exception e) {
            return failureFor(buildRequest(comic, LocalDate.now(clock)), "latest strip for " + comic.getName(), e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ComicDownloadResult downloadStrip(Comic comic, int stripNumber) {
        // Its date is known only once it is downloaded, so a failure carries none
        ComicDownloadRequest request = buildRequest(comic, null).toBuilder().stripNumber(stripNumber).build();
        try {
            throttleService.await(getSource());
            IndexedStripData data = fetchStrip(comic, stripNumber);
            if (data.stripNumber() != stripNumber) {
                throw new StripUnavailableException("The source answered with strip #" + data.stripNumber() + " when asked for #" + stripNumber);
            }
            return buildResult(request.toBuilder().date(data.actualDate()).build(), data);
        } catch (Exception e) {
            return failureFor(request, "strip #" + stripNumber + " for " + comic.getName(), e);
        }
    }

    private ComicDownloadResult buildResult(ComicDownloadRequest request, IndexedStripData data) {
        // Validate image integrity using shared helper
        ImageValidationResult validation = validateImage(data.imageData(),
                request.getComicName(), "strip #" + data.stripNumber());
        if (validation == null || !validation.isValid()) {
            String detail = validation != null ? validation.getErrorMessage() : "empty data";
            return ComicDownloadResult.failure(request,
                    String.format("Invalid image for strip #%d: %s", data.stripNumber(), detail), FailureKind.UNAVAILABLE);
        }

        return ComicDownloadResult.successWithMetadata(request, data.imageData(),
                data.actualDate(), data.stripNumber(), data.text()).toBuilder().extraImages(data.extraImages()).build();
    }

    private ComicDownloadRequest buildRequest(Comic comic, LocalDate date) {
        return ComicDownloadRequest.builder()
                .comicId(comic.getId())
                .comicName(comic.getName())
                .source(getSource())
                .sourceIdentifier(comic.getSourceIdentifier())
                .date(date)
                .build();
    }

    /**
     * Fetches the latest strip from the source.
     * Concrete strategies implement this to handle source-specific page fetching and parsing.
     *
     * @throws Exception If an error occurs during fetching
     */
    protected abstract IndexedStripData fetchLatestStrip(Comic comic) throws Exception;

    /**
     * Fetches a specific strip by number from the source.
     * Concrete strategies implement this to handle source-specific page fetching and parsing.
     *
     * @throws Exception If an error occurs during fetching
     */
    protected abstract IndexedStripData fetchStrip(Comic comic, int stripNumber) throws Exception;
}
