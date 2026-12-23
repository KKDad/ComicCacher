package org.stapledon.engine.batch;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.util.MdcTaskDecorator;
import org.stapledon.engine.management.StripDownloadService;
import org.stapledon.engine.promotion.DevInstance;
import org.stapledon.engine.source.BackfillMode;

/**
 * Fetches the full archives that are wanted, for ArchiveBackfillJob. Sources run side by side and are paced only by their own throttle; one source's
 * comics go one after another. What a run doesn't get to, the next one continues.
 */
@Slf4j
@Service
public class ArchiveBackfillService {

    /** Strips between two saves of the backfill state, so a restart loses little. */
    private static final int STRIPS_PER_SAVE = 25;

    private final ArchiveBackfillStrategy archiveStrategy;
    private final BackfillCandidates candidates;
    private final BackfillConfigurationService config;
    private final BackfillStateService backfillState;
    private final DevInstance dev;
    private final StripDownloadService stripDownloads;
    private final int maxPerRun;

    /**
     * Allows {@code maxPerRun} strips per source and run.
     */
    public ArchiveBackfillService(ArchiveBackfillStrategy archiveStrategy, BackfillCandidates candidates, BackfillConfigurationService config,
            BackfillStateService backfillState, DevInstance dev, StripDownloadService stripDownloads,
            @Value("${batch.archive-backfill.max-per-run:1500}") int maxPerRun) {
        this.archiveStrategy = archiveStrategy;
        this.candidates = candidates;
        this.config = config;
        this.backfillState = backfillState;
        this.dev = dev;
        this.stripDownloads = stripDownloads;
        this.maxPerRun = maxPerRun;
    }

    /**
     * How a run went.
     */
    public record ArchiveRunResult(int attempted, int saved) {
    }

    /**
     * Where a comic's full archive stands. {@code stripsLeft} is null while the comic's first or newest strip isn't known.
     */
    public record ArchiveProgress(ArchiveStatus status, OffsetDateTime completedAt, Integer stripsLeft, int stripsGivenUp) {
    }

    /**
     * Whether a comic's full archive is fetched, and done.
     */
    public enum ArchiveStatus {
        /** Not wanted. */
        OFF,
        /** Strips are left to fetch. */
        IN_PROGRESS,
        /** Every strip is stored or given up. */
        COMPLETE
    }

    /**
     * Whether this instance copies full archives from another (dev), which then decides which comics get one, instead of fetching them.
     */
    public boolean isCopiedFromDev() {
        return dev.isConfigured();
    }

    /**
     * Whether the comic's full archive is fetched.
     */
    public boolean isWanted(Comic comic) {
        return candidates.modeOf(comic) == BackfillMode.ARCHIVE;
    }

    /**
     * Where the comic's full archive stands, from what is stored; empty when its source can't serve one.
     */
    public Optional<ArchiveProgress> progress(Comic comic) {
        if (!candidates.isArchiveAvailable(comic)) {
            return Optional.empty();
        }
        int givenUp = backfillState.archiveGivenUpCount(comic);
        if (!isWanted(comic)) {
            return Optional.of(new ArchiveProgress(ArchiveStatus.OFF, null, null, givenUp));
        }
        Integer left = archiveStrategy.stripsLeft(comic).orElse(null);
        return backfillState.completedArchive(comic)
                .filter(_ -> left != null && left == 0)
                .map(archive -> new ArchiveProgress(ArchiveStatus.COMPLETE, archive.getCompletedAt(), left, givenUp))
                .or(() -> Optional.of(new ArchiveProgress(ArchiveStatus.IN_PROGRESS, null, left, givenUp)));
    }

    /**
     * True when a run would have anything to fetch. Never calls a source. Records an archive that turns out to have everything as complete.
     */
    public boolean hasMissingStrips() {
        if (isCopiedFromDev()) {
            return false;
        }
        boolean missing = archivesBySource(null, null).entrySet().stream().anyMatch(entry -> candidates.budget(entry.getKey(), maxPerRun) > 0
                && !archiveStrategy.select(entry.getKey(), entry.getValue(), 1, BackfillScan.localOnly()).isEmpty());
        backfillState.flush();
        return missing;
    }

    /**
     * Fetches missing strips of the full archives wanted, optionally only one source's or one comic's. Returns when every source is done or stopped. Does
     * nothing on an instance that copies them from dev.
     */
    public ArchiveRunResult run(String sourceFilter, Integer comicId) {
        if (isCopiedFromDev()) {
            log.info("Full archives are copied by the promotion from dev here; nothing to fetch");
            return new ArchiveRunResult(0, 0);
        }
        Map<String, List<Comic>> archives = archivesBySource(sourceFilter, comicId);
        AtomicInteger attempted = new AtomicInteger();
        AtomicInteger saved = new AtomicInteger();
        MdcTaskDecorator withLogContext = new MdcTaskDecorator();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> sources = new ArrayList<>();
            archives.forEach((source, comics) -> sources.add(executor.submit(withLogContext.decorate(() -> runSource(source, comics, attempted, saved)))));
            for (Future<?> source : sources) {
                waitFor(source);
            }
        } finally {
            backfillState.flush();
        }
        log.info("Archive backfill done: {} of {} strips saved, from {} sources", saved, attempted, archives.size());
        return new ArchiveRunResult(attempted.get(), saved.get());
    }

    private void runSource(String source, List<Comic> comics, AtomicInteger attempted, AtomicInteger saved) {
        int budget = candidates.budget(source, maxPerRun);
        if (budget <= 0) {
            return;
        }
        List<BackfillTask> tasks = archiveStrategy.select(source, comics, budget, BackfillScan.forRun());
        log.info("Fetching {} archive strips from {}", tasks.size(), source);
        BackfillRun run = new BackfillRun(stripDownloads, backfillState, config.getMaxConsecutiveFailures());
        int done = 0;
        for (BackfillTask task : tasks) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            if (run.isStopped(task) || !candidates.isArchiveStillWanted(task.comic().getId())) {
                continue;
            }
            attempted.incrementAndGet();
            if (BackfillOutcome.of(run.download(task, archiveStrategy)) == BackfillOutcome.SAVED) {
                saved.incrementAndGet();
            }
            done++;
            if (done % STRIPS_PER_SAVE == 0) {
                backfillState.flush();
                log.info("Archive backfill of {}: {} of {} strips done, now at {} {}", source, done, tasks.size(), task.comic().getName(), task.target());
            }
        }
        // Records the archive as complete now if that was the last of it, rather than at the next scheduled run
        archiveStrategy.select(source, comics, 1, BackfillScan.localOnly());
    }

    private static void waitFor(Future<?> source) {
        try {
            source.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Archive backfill interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("Archive backfill failed", e.getCause());
        }
    }

    private Map<String, List<Comic>> archivesBySource(String sourceFilter, Integer comicId) {
        Map<String, List<Comic>> archives = new LinkedHashMap<>();
        candidates.bySource(sourceFilter, comicId).forEach((source, comics) -> {
            List<Comic> wanted = comics.stream().filter(this::isWanted).toList();
            if (!wanted.isEmpty()) {
                archives.put(source, wanted);
            }
        });
        return archives;
    }
}
