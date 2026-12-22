package org.stapledon.engine.source;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.util.LogContext;
import org.stapledon.engine.downloader.DownloadFailure;
import org.stapledon.engine.downloader.DownloaderConstants;
import org.stapledon.engine.downloader.RateLimitedException;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.source.SourceCatalogState.SourceEntries;

/**
 * Reads the descriptions and tags of catalog comics from their own pages, for sources whose catalog doesn't carry them. Runs in
 * {@code SourceCatalogJob}, a limited number per run.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogDetailsService {

    static final int DETAILS_MIN_DAYS = 30;
    static final int DETAILS_MAX_DAYS = 90;

    private final SourceRegistry sources;
    private final SourceCatalogRepository repository;
    private final ComicRecordService comics;
    private final Clock clock;

    /**
     * Reads due details (see {@link SourceCatalogRepository#isDetailsDue}) for up to {@code limit} listed comics of each source that has a
     * {@link DetailsFetcher}, on the calling thread, configured comics first. Each answer is kept for a random {@value #DETAILS_MIN_DAYS}–
     * {@value #DETAILS_MAX_DAYS} days so later reads spread out; a failure is retried the next day. An HTTP 429 stops that source for this run (the
     * fetcher has already backed the source off), and so do {@link DownloaderConstants#BLOCKED_IN_A_ROW_TO_STOP_SOURCE} HTTP 403s in a row. Returns how
     * many were read.
     */
    public int fetchDueDetails(int limit) {
        int read = 0;
        for (ComicSource source : sources.all()) {
            Optional<DetailsFetcher> fetcher = source.detailsFetcher();
            if (fetcher.isEmpty()) {
                continue;
            }
            OffsetDateTime now = OffsetDateTime.now(clock);
            Set<String> configured = source.comicsByIdentifier(comics.getAllComics()).keySet();
            List<String> due = repository.find(source.id()).map(SourceEntries::getEntries).orElse(Map.of()).entrySet().stream()
                    .filter(e -> SourceCatalogRepository.isDetailsDue(e.getValue(), now))
                    .map(Map.Entry::getKey)
                    .sorted(Comparator.comparing((String id) -> !configured.contains(id)))
                    .limit(limit)
                    .toList();
            int readHere = 0;
            int failed = 0;
            int blockedInARow = 0;
            for (String identifier : due) {
                if (blockedInARow >= DownloaderConstants.BLOCKED_IN_A_ROW_TO_STOP_SOURCE) {
                    log.warn("Details for {} stopped after {} HTTP 403s in a row; the rest wait for the next run", source.id(), blockedInARow);
                    break;
                }
                try (var _ = MDC.putCloseable(LogContext.COMIC, source.id() + "/" + identifier)) {
                    Optional<CatalogDetails> details = fetcher.get().fetch(identifier);
                    repository.recordDetails(source.id(), identifier, details.orElse(new CatalogDetails(null, List.of())), detailsExpiry());
                    readHere++;
                    blockedInARow = 0;
                } catch (RateLimitedException e) {
                    log.warn("Details for {} stopped after HTTP 429 ({}); the rest wait for the next run", source.id(), e.getMessage());
                    break;
                } catch (IOException | RuntimeException e) {
                    log.warn("Could not read details of {}/{}: {}", source.id(), identifier, e.toString());
                    repository.recordDetails(source.id(), identifier, null, OffsetDateTime.now(clock).plusDays(1));
                    failed++;
                    blockedInARow = DownloadFailure.of(e).kind() == FailureKind.BLOCKED ? blockedInARow + 1 : 0;
                }
            }
            if (!due.isEmpty()) {
                log.info("Details for {}: {} due, {} read, {} failed", source.id(), due.size(), readHere, failed);
            }
            read += readHere;
        }
        return read;
    }

    /**
     * True when details or thumbnails are due for the job. Reads only {@code source-catalog.json}.
     */
    public boolean hasDueBackgroundWork() {
        Set<String> withDetails = sources.all().stream().filter(s -> s.detailsFetcher().isPresent()).map(ComicSource::id).collect(Collectors.toSet());
        return repository.hasDueWork(withDetails, CatalogThumbnailService.FAILURE_RETRY);
    }

    private OffsetDateTime detailsExpiry() {
        return OffsetDateTime.now(clock).plusDays(ThreadLocalRandom.current().nextLong(DETAILS_MIN_DAYS, DETAILS_MAX_DAYS + 1));
    }
}
