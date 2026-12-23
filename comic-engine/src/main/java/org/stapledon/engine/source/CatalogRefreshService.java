package org.stapledon.engine.source;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.source.SourceCatalogRepository.MergeResult;
import org.stapledon.engine.source.SourceCatalogState.Entry;
import org.stapledon.engine.source.SourceCatalogState.SourceEntries;

/**
 * Refreshes each source's catalog, one refresh per source at a time, and fills in what the new catalog says about comics that are already configured.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogRefreshService {

    private final SourceRegistry sources;
    private final SourceCatalogRepository repository;
    private final ComicRecordService comics;
    private final StartDetectionService starts;
    private final Clock clock;

    private final Map<String, ReentrantLock> refreshLocks = new ConcurrentHashMap<>();

    /**
     * How a catalog refresh went.
     */
    public enum RefreshStatus {
        ALREADY_RUNNING,
        FAILED,
        NO_CATALOG,
        REFRESHED,
        UNKNOWN_SOURCE
    }

    /**
     * A catalog refresh's outcome, with what changed when it worked and why not when it didn't.
     */
    public record RefreshResult(RefreshStatus status, MergeResult changes, String error) {
    }

    /**
     * Reads the catalogs that need no request and were never read, so a source that is new in this version can be added from at once instead of after the
     * next SourceCatalogJob.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void readNewBuiltInCatalogs() {
        sources.all().stream()
                .filter(source -> source.catalog().filter(SourceCatalog::isBuiltIn).isPresent())
                .map(ComicSource::id)
                .filter(source -> repository.find(source).map(SourceEntries::getLastRefreshed).isEmpty())
                .forEach(this::refresh);
    }

    /**
     * Reads a source's catalog and merges it into {@code source-catalog.json}. One refresh per source at a time; a second caller gets
     * {@link RefreshStatus#ALREADY_RUNNING} at once. A failure keeps the stored catalog and records the error.
     */
    public RefreshResult refresh(String sourceId) {
        Optional<ComicSource> found = sources.find(sourceId);
        if (found.isEmpty()) {
            return new RefreshResult(RefreshStatus.UNKNOWN_SOURCE, null, "Unknown source " + sourceId);
        }
        ComicSource source = found.get();
        Optional<SourceCatalog> catalog = source.catalog();
        if (catalog.isEmpty()) {
            return new RefreshResult(RefreshStatus.NO_CATALOG, null, source.displayName() + " has no catalog");
        }
        ReentrantLock lock = refreshLocks.computeIfAbsent(sourceId, _ -> new ReentrantLock());
        if (!lock.tryLock()) {
            return new RefreshResult(RefreshStatus.ALREADY_RUNNING, null, null);
        }
        long start = System.nanoTime();
        try {
            List<SourceCatalogEntry> entries = catalog.get().fetch();
            MergeResult changes = repository.merge(sourceId, entries);
            log.info("Catalog refresh {}: {} entries (+{} new, {} removed, {} back) in {}s", sourceId, changes.total(), changes.added(), changes.removed(),
                    changes.returned(), Duration.ofNanos(System.nanoTime() - start).toSeconds());
            starts.applyCatalogStarts(source);
            applyCatalogAuthors(source);
            return new RefreshResult(RefreshStatus.REFRESHED, changes, null);
        } catch (IOException | RuntimeException e) {
            // Expected when the source is down, rate limits us or changes its layout: one line, no stack trace
            log.warn("Catalog refresh {} failed after {}s: {}", sourceId, Duration.ofNanos(System.nanoTime() - start).toSeconds(), e.toString());
            repository.recordFailure(sourceId, e.getMessage() != null ? e.getMessage() : e.toString());
            return new RefreshResult(RefreshStatus.FAILED, null, e.getMessage());
        } finally {
            lock.unlock();
        }
    }

    /**
     * True while a catalog refresh for the source is running.
     */
    public boolean isRefreshing(String sourceId) {
        ReentrantLock lock = refreshLocks.get(sourceId);
        return lock != null && lock.isLocked();
    }

    /**
     * True when the source has a catalog that was never read, or was last read longer ago than {@code maxAge}.
     */
    public boolean isStale(String sourceId, Duration maxAge) {
        if (sources.find(sourceId).flatMap(ComicSource::catalog).isEmpty()) {
            return false;
        }
        return repository.find(sourceId)
                .map(SourceEntries::getLastRefreshed)
                .map(refreshed -> refreshed.plus(maxAge).isBefore(OffsetDateTime.now(clock)))
                .orElse(true);
    }

    /**
     * Fills in the author of each of the source's comics that has none, or only a source's name ("Comics Kingdom"), from its catalog entry.
     */
    private void applyCatalogAuthors(ComicSource source) {
        Map<String, Entry> entries = repository.find(source.id()).map(SourceEntries::getEntries).orElse(Map.of());
        Set<String> sourceNames = sources.all().stream().map(ComicSource::displayName).collect(Collectors.toSet());
        int filled = 0;
        for (Comic comic : source.comicsIn(comics.getAllComics())) {
            Entry entry = entries.get(source.identifierFor(comic));
            if (lacksAuthor(comic, sourceNames) && entry != null && entry.getAuthor() != null && !entry.getAuthor().isBlank()) {
                comics.updateComic(comic.getId(), current -> lacksAuthor(current, sourceNames) ? current.toBuilder().author(entry.getAuthor()).build() : current);
                filled++;
            }
        }
        if (filled > 0) {
            log.info("Catalog refresh {}: filled in the author of {} comics from the catalog", source.id(), filled);
        }
    }

    private static boolean lacksAuthor(Comic comic, Set<String> sourceNames) {
        String author = comic.getAuthor();
        return author == null || author.isBlank() || sourceNames.contains(author);
    }
}
