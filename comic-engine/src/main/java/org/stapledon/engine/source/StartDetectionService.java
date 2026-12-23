package org.stapledon.engine.source;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.StartSource;
import org.stapledon.engine.downloader.DownloadFailure;
import org.stapledon.engine.downloader.DownloaderConstants;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.source.SourceCatalogState.Entry;
import org.stapledon.engine.source.SourceCatalogState.SourceEntries;

/**
 * Finds where configured comics start at their source, by asking the source or from its catalog, and saves it on the comic unless an admin set the
 * start. A detection asked for on the Sources page is queued on the {@code catalogTaskExecutor}, so the request never waits on a source's throttle.
 */
@Slf4j
@Service
public class StartDetectionService {

    private final SourceRegistry sources;
    private final SourceCatalogRepository repository;
    private final ComicRecordService comics;
    private final ComicTaskQueue queue;

    /**
     * Queues requested detections on {@code executor}.
     */
    public StartDetectionService(SourceRegistry sources, SourceCatalogRepository repository, ComicRecordService comics,
            @Qualifier("catalogTaskExecutor") Executor executor) {
        this.sources = sources;
        this.repository = repository;
        this.comics = comics;
        this.queue = new ComicTaskQueue(executor, comics);
    }

    /**
     * Where the source says a configured comic starts, when known: from its catalog entry or a past detection.
     */
    public Optional<StartInfo> reportedStart(Comic comic) {
        return sources.find(comic.getSource())
                .flatMap(source -> repository.find(source.id()).map(c -> c.getEntries().get(source.identifierFor(comic))))
                .flatMap(StartDetectionService::startIn);
    }

    /**
     * The start a catalog entry holds, if it holds one.
     */
    static Optional<StartInfo> startIn(Entry entry) {
        return Optional.of(new StartInfo(entry.getStartDate(), entry.getStartStripNumber()))
                .filter(start -> start.date() != null || start.stripNumber() != null);
    }

    /**
     * True while start detection for this comic is queued or running.
     */
    public boolean isStartPending(int comicId) {
        return queue.isPending(comicId);
    }

    /**
     * Queues start detection for a configured comic. Returns false when the comic doesn't exist, its source can't detect starts, or the queue is full.
     */
    public boolean requestStartDetection(int comicId) {
        Optional<Comic> comic = comics.getComic(comicId);
        if (comic.isEmpty() || sources.find(comic.get().getSource()).flatMap(ComicSource::startDetector).isEmpty()) {
            return false;
        }
        return queue.submit(comicId, () -> comics.getComic(comicId).ifPresent(this::detectStart));
    }

    /**
     * What start detection found.
     */
    public enum DetectionOutcome {
        /** Saved on the comic. */
        APPLIED,
        /** The source can't detect starts, or the request failed. */
        FAILED,
        /** The source didn't say. */
        NOT_FOUND,
        /** HTTP 429 after the throttle's retries; the source is backed off. */
        RATE_LIMITED,
        /** HTTP 403: the source refused the request. */
        BLOCKED,
        /** Recorded only: the comic has a value an admin set, or was deleted meanwhile. */
        RECORDED
    }

    /**
     * Asks the comic's source where it starts, records the answer on its catalog entry, and saves it on the comic unless an admin set the start.
     */
    public DetectionOutcome detectStart(Comic comic) {
        Optional<ComicSource> source = sources.find(comic.getSource());
        Optional<StartDetector> detector = source.flatMap(ComicSource::startDetector);
        if (detector.isEmpty()) {
            return DetectionOutcome.FAILED;
        }
        try {
            Optional<StartInfo> start = detector.get().detect(comic);
            if (start.isEmpty()) {
                log.info("Start of {} not found at {}", comic.getName(), source.get().displayName());
                return DetectionOutcome.NOT_FOUND;
            }
            repository.recordStart(source.get().id(), source.get().identifierFor(comic), start.get());
            // An admin may have set the start, or deleted the comic, while the source was asked
            Optional<Comic> saved = comics.updateComic(comic.getId(),
                    current -> current.getStartSource() == StartSource.MANUAL ? current : withDetectedStart(current, start.get()));
            if (saved.isEmpty() || saved.get().getStartSource() == StartSource.MANUAL) {
                log.info("Start of {} at {}: {} ({})", comic.getName(), source.get().displayName(), describe(start.get()),
                        saved.isEmpty() ? "the comic was deleted" : "kept the admin's value");
                return DetectionOutcome.RECORDED;
            }
            log.info("Start of {} detected at {}: {}", comic.getName(), source.get().displayName(), describe(start.get()));
            return DetectionOutcome.APPLIED;
        } catch (IOException | RuntimeException e) {
            return switch (DownloadFailure.of(e).kind()) {
                case RATE_LIMITED -> {
                    log.warn("Start detection for {} rate limited: {}", comic.getName(), e.getMessage());
                    yield DetectionOutcome.RATE_LIMITED;
                }
                case BLOCKED -> {
                    log.warn("Start detection for {} blocked (HTTP 403): {}", comic.getName(), e.getMessage());
                    yield DetectionOutcome.BLOCKED;
                }
                case UNAVAILABLE, ERROR -> {
                    log.warn("Start detection for {} failed: {}", comic.getName(), e.toString());
                    yield DetectionOutcome.FAILED;
                }
            };
        }
    }

    /**
     * Detects starts for up to {@code limit} configured comics of each source that have none yet, on the calling thread. Returns how many were saved.
     * A 429, or {@link DownloaderConstants#BLOCKED_IN_A_ROW_TO_STOP_SOURCE} 403s in a row, stop that source for this run.
     */
    public int detectMissingStarts(int limit) {
        int applied = 0;
        for (ComicSource source : sources.all()) {
            if (source.startDetector().isEmpty()) {
                continue;
            }
            List<Comic> missing = source.comicsIn(comics.getAllComics()).stream()
                    .filter(comic -> comic.getStartSource() == null && (source.indexed() ? comic.getFirstStripNumber() == null : comic.getSourceStartDate() == null))
                    .limit(limit)
                    .toList();
            int blockedInARow = 0;
            for (Comic comic : missing) {
                DetectionOutcome outcome = detectStart(comic);
                blockedInARow = outcome == DetectionOutcome.BLOCKED ? blockedInARow + 1 : 0;
                if (outcome == DetectionOutcome.APPLIED) {
                    applied++;
                } else if (outcome == DetectionOutcome.RATE_LIMITED) {
                    log.warn("Start detection for {} stopped after HTTP 429; the rest wait for the next run", source.id());
                    break;
                } else if (blockedInARow >= DownloaderConstants.BLOCKED_IN_A_ROW_TO_STOP_SOURCE) {
                    log.warn("Start detection for {} stopped after {} HTTP 403s in a row; the rest wait for the next run", source.id(), blockedInARow);
                    break;
                }
            }
        }
        return applied;
    }

    /**
     * Gives configured comics with no start value the start their catalog entry reports (Comics Kingdom lists every comic's oldest strip).
     */
    void applyCatalogStarts(ComicSource source) {
        Map<String, Entry> entries = repository.find(source.id()).map(SourceEntries::getEntries).orElse(Map.of());
        for (Comic comic : source.comicsIn(comics.getAllComics())) {
            Entry entry = entries.get(source.identifierFor(comic));
            if (entry != null && entry.getStartDate() != null && lacksStart(comic) && !source.indexed()) {
                comics.updateComic(comic.getId(), current -> lacksStart(current) ? withDetectedStart(current, StartInfo.ofDate(entry.getStartDate())) : current);
            }
        }
    }

    private static boolean lacksStart(Comic comic) {
        return comic.getStartSource() == null && comic.getSourceStartDate() == null;
    }

    private static Comic withDetectedStart(Comic comic, StartInfo start) {
        LocalDate date = Optional.ofNullable(start.date()).orElse(comic.getSourceStartDate());
        Integer stripNumber = Optional.ofNullable(start.stripNumber()).orElse(comic.getFirstStripNumber());
        boolean unchanged = Objects.equals(date, comic.getSourceStartDate()) && Objects.equals(stripNumber, comic.getFirstStripNumber());
        if (unchanged && comic.getStartSource() != null) {
            return comic;
        }
        return comic.toBuilder().sourceStartDate(date).firstStripNumber(stripNumber).startSource(StartSource.DETECTED).build();
    }

    private static String describe(StartInfo start) {
        return start.date() != null ? start.date().toString() : "#" + start.stripNumber();
    }
}
