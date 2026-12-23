package org.stapledon.engine.downloader;

import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.service.RetrievalStatusService;

/**
 * Implementation of the DownloaderFacade interface.
 * Coordinates comic downloading operations using registered downloader
 * strategies.
 */
@Slf4j
@ToString
@Component
@RequiredArgsConstructor
public class ComicDownloaderFacade implements DownloaderFacade {

    private final Map<String, ComicDownloaderStrategy> downloaderStrategies = new ConcurrentHashMap<>();
    private final RetrievalStatusService retrievalStatusService;
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public ComicDownloadResult downloadStrip(ComicDownloadRequest request) {
        String source = request.getSource();
        if (source == null || source.isEmpty()) {
            return reject(request, String.format("Comic '%s' has null or empty source", request.getComicName()));
        }

        String what = String.format("comic %s for date %s", request.getComicName(), request.getDate());
        return switch (downloaderStrategies.get(source)) {
            case null -> reject(request, String.format("No downloader strategy registered for source: %s", source));
            case DailyComicDownloaderStrategy daily -> attempt(request, what, _ -> request, () -> daily.downloadStrip(request));
            // An indexed comic asked for by date gets its latest strip, recorded under the date asked for
            case IndexedComicDownloaderStrategy indexed -> attempt(request, what, _ -> request, () -> indexed.downloadLatestStrip(Comic.builder()
                    .id(request.getComicId())
                    .name(request.getComicName())
                    .source(source)
                    .sourceIdentifier(request.getSourceIdentifier())
                    .build()));
            default -> reject(request, String.format("Strategy for source '%s' does not implement a known download interface", source));
        };
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ComicDownloadResult downloadStrip(Comic comic, int stripNumber) {
        // The date of a strip that couldn't be downloaded isn't known, so its failure is recorded by number: a date would make it some day's result
        ComicDownloadRequest request = buildRequestFromComic(comic).toBuilder().date(null).stripNumber(stripNumber).build();
        return downloadIndexed(comic, request, String.format("strip #%d for %s", stripNumber, comic.getName()),
                result -> result.isSuccessful() ? result.getRequest() : request, indexed -> indexed.downloadStrip(comic, stripNumber));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<byte[]> downloadAvatar(int comicId, String comicName, String source, String sourceIdentifier) {
        ComicDownloaderStrategy strategy = downloaderStrategies.get(source);
        if (strategy == null) {
            log.error("No downloader strategy registered for source: {}", source);
            return Optional.empty();
        }

        try {
            log.debug("Downloading avatar for comic {} from source {}", comicName, source);
            return strategy.downloadAvatar(comicId, comicName, sourceIdentifier);
        } catch (Exception e) {
            log.error("Error downloading avatar for comic {}: {}", comicName, e.getMessage(), e);
            return Optional.empty();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ComicDownloadResult downloadLatestStrip(Comic comic) {
        // The result's own request carries the strip's date
        return downloadIndexed(comic, buildRequestFromComic(comic), "latest strip for " + comic.getName(), ComicDownloadResult::getRequest,
                indexed -> indexed.downloadLatestStrip(comic));
    }

    private ComicDownloadResult downloadIndexed(Comic comic, ComicDownloadRequest request, String what,
            Function<ComicDownloadResult, ComicDownloadRequest> recordedAs, Function<IndexedComicDownloaderStrategy, ComicDownloadResult> download) {
        if (!(downloaderStrategies.get(comic.getSource()) instanceof IndexedComicDownloaderStrategy indexed)) {
            return reject(request, String.format("No indexed downloader strategy for source: %s", comic.getSource()));
        }
        return attempt(request, what, recordedAs, () -> download.apply(indexed));
    }

    /**
     * Runs one download and records how it went. {@code what} names it in the error when the strategy throws, and {@code recordedAs} picks the
     * request (and so the date) its result is recorded under.
     */
    private ComicDownloadResult attempt(ComicDownloadRequest request, String what, Function<ComicDownloadResult, ComicDownloadRequest> recordedAs,
            Supplier<ComicDownloadResult> download) {
        Instant startTime = Instant.now();
        try {
            ComicDownloadResult result = download.get();
            recordResult(recordedAs.apply(result), result, startTime);
            return result;
        } catch (Exception e) {
            String errorMessage = String.format("Error downloading %s: %s", what, e.getMessage());
            log.error(errorMessage, e);
            recordFailure(request, determineErrorStatus(e), errorMessage, startTime, null);
            return ComicDownloadResult.failure(request, errorMessage);
        }
    }

    /**
     * Records and returns the failure of a download that no strategy can run.
     */
    private ComicDownloadResult reject(ComicDownloadRequest request, String errorMessage) {
        log.error(errorMessage);
        recordFailure(request, ComicRetrievalStatus.UNKNOWN_ERROR, errorMessage, Instant.now(), null);
        return ComicDownloadResult.failure(request, errorMessage);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isIndexedSource(String source) {
        ComicDownloaderStrategy strategy = downloaderStrategies.get(source);
        return strategy instanceof IndexedComicDownloaderStrategy;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int releaseDelayDays(String source) {
        return downloaderStrategies.get(source) instanceof DailyComicDownloaderStrategy daily ? daily.releaseDelayDays() : 0;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isHeldBack(String source, LocalDate date) throws IOException {
        return downloaderStrategies.get(source) instanceof DailyComicDownloaderStrategy daily && daily.isHeldBack(date);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean hasRunEnded(String source) {
        return downloaderStrategies.get(source) instanceof IndexedComicDownloaderStrategy indexed && indexed.runEnded();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean movesTakenDates(String source) {
        return downloaderStrategies.get(source) instanceof IndexedComicDownloaderStrategy indexed && indexed.movesTakenDates();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean publishesIrregularly(String source) {
        return downloaderStrategies.get(source) instanceof IndexedComicDownloaderStrategy indexed && indexed.publishesIrregularly();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Integer> latestStripNumber(String source) {
        return downloaderStrategies.get(source) instanceof IndexedComicDownloaderStrategy indexed ? indexed.latestStripNumber() : Optional.empty();
    }

    private ComicDownloadRequest buildRequestFromComic(Comic comic) {
        return ComicDownloadRequest.builder()
                .comicId(comic.getId())
                .comicName(comic.getName())
                .source(comic.getSource())
                .sourceIdentifier(comic.getSourceIdentifier())
                .date(LocalDate.now(clock))
                .build();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void registerDownloaderStrategy(String source, ComicDownloaderStrategy strategy) {
        if (source == null || source.isEmpty()) {
            throw new IllegalArgumentException("Source cannot be null or empty");
        }
        if (strategy == null) {
            throw new IllegalArgumentException("Strategy cannot be null");
        }

        log.info("Registering downloader strategy for source: {}", source);
        downloaderStrategies.put(source, strategy);
    }

    private ComicRetrievalStatus determineErrorStatus(Exception e) {
        // AccessDeniedException is an IOException, so it must come first. HTTP error statuses stay NETWORK_ERROR.
        return switch (e) {
            case java.nio.file.AccessDeniedException _ -> ComicRetrievalStatus.STORAGE_ERROR;
            case java.io.IOException _ -> ComicRetrievalStatus.NETWORK_ERROR;
            default -> ComicRetrievalStatus.UNKNOWN_ERROR;
        };
    }

    /**
     * Records a strategy's result. Failures are filed by what went wrong, keeping the source's HTTP status when there was one: only a genuinely
     * missing or invalid strip counts as {@code COMIC_UNAVAILABLE}, an HTTP 429 counts as {@code RATE_LIMITED}, and an HTTP 403 stays
     * {@code NETWORK_ERROR} with its status.
     */
    private void recordResult(ComicDownloadRequest request, ComicDownloadResult result, Instant startTime) {
        if (result.isSuccessful()) {
            recordSuccess(request, result, startTime);
            return;
        }
        ComicRetrievalStatus status = switch (result.getFailureKind()) {
            case RATE_LIMITED -> ComicRetrievalStatus.RATE_LIMITED;
            case BLOCKED -> ComicRetrievalStatus.NETWORK_ERROR;
            case ERROR -> result.getHttpStatus() != null ? ComicRetrievalStatus.NETWORK_ERROR : ComicRetrievalStatus.UNKNOWN_ERROR;
            case UNAVAILABLE -> ComicRetrievalStatus.COMIC_UNAVAILABLE;
        };
        recordFailure(request, status, result.getErrorMessage(), startTime, result.getHttpStatus());
    }

    private void recordSuccess(ComicDownloadRequest request, ComicDownloadResult result, Instant startTime) {
        long durationMs = Duration.between(startTime, Instant.now()).toMillis();

        ComicRetrievalRecord record = ComicRetrievalRecord.success(
                request.getComicId(),
                request.getComicName(),
                request.getDate(),
                request.getSource(),
                durationMs,
                (long) result.getImageData().length).toBuilder().stripNumber(result.getStripNumber()).build();

        retrievalStatusService.recordRetrievalResult(record);
    }

    private void recordFailure(
            ComicDownloadRequest request,
            ComicRetrievalStatus status,
            String errorMessage,
            Instant startTime,
            Integer httpStatusCode) {

        long durationMs = Duration.between(startTime, Instant.now()).toMillis();

        retrievalStatusService.recordRetrievalResult(ComicRetrievalRecord.failure(request, status, errorMessage, durationMs, httpStatusCode));
    }
}
