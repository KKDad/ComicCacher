package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.util.LogContext;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.batch.BackfillTask.StripBackfillTask;
import org.stapledon.engine.downloader.DownloaderConstants;
import org.stapledon.engine.management.StripDownloadService;

/**
 * Downloads one run's strips, and stops asking once that is pointless: for a source after an HTTP 429 or
 * {@link DownloaderConstants#BLOCKED_IN_A_ROW_TO_STOP_SOURCE} HTTP 403s in a row, and for a comic after {@code max-consecutive-failures} of what its
 * {@link BackfillStrategy} calls a failure in a row. Used by one thread.
 */
@Slf4j
@RequiredArgsConstructor
public class BackfillRun {

    private final StripDownloadService stripDownloads;
    private final BackfillStateService backfillState;
    private final int maxConsecutiveFailures;

    private final Set<String> stoppedSources = new HashSet<>();
    private final Set<Integer> stoppedComics = new HashSet<>();
    private final Map<String, Integer> blockedInARow = new HashMap<>();
    private final Map<Integer, Integer> failuresInARow = new HashMap<>();

    /**
     * True when this run has stopped asking for the task's comic or its source.
     */
    public boolean isStopped(BackfillTask task) {
        return stoppedSources.contains(task.comic().getSource()) || stoppedComics.contains(task.comic().getId());
    }

    /**
     * Downloads and saves one strip, and hands the strategy what it came to. An HTTP 429 fails at once. Empty when nothing was saved: the strip was already
     * stored, or storing it failed.
     */
    public Optional<ComicDownloadResult> download(BackfillTask task, BackfillStrategy strategy) {
        try (var _ = MDC.putCloseable(LogContext.COMIC, task.comic().getName());
                var _ = MDC.putCloseable(task instanceof StripBackfillTask ? LogContext.STRIP : LogContext.DATE, task.target())) {
            Optional<ComicDownloadResult> result = fetch(task);
            if (Thread.currentThread().isInterrupted()) {
                log.warn("Backfill interrupted for {} ({})", task.comic().getName(), task.target());
                return result;
            }
            backfillState.recordAttempt(task.comic().getSource());
            BackfillOutcome outcome = BackfillOutcome.of(result);
            if (outcome != BackfillOutcome.REFUSED) {
                strategy.learn(task, outcome);
                noteFailure(task, strategy.isFailure(task, outcome));
            }
            result.ifPresent(answer -> noteSourceResponse(task.comic().getSource(), answer, strategy));
            return result;
        }
    }

    /**
     * An exception becomes a failed result, so it is counted and not lost.
     */
    private Optional<ComicDownloadResult> fetch(BackfillTask task) {
        try {
            return switch (task) {
                case DateBackfillTask(var comic, var date) -> stripDownloads.downloadStripForDate(comic, date, true);
                case StripBackfillTask(var comic, var stripNumber) -> stripDownloads.downloadStripByNumber(comic, stripNumber);
            };
        } catch (RuntimeException e) {
            log.error("Error backfilling {} ({})", task.comic().getName(), task.target(), e);
            return Optional.of(failedResult(task, "Error backfilling: " + e.getMessage()));
        }
    }

    private void noteFailure(BackfillTask task, boolean failure) {
        int comicId = task.comic().getId();
        if (!failure) {
            failuresInARow.remove(comicId);
            return;
        }
        int failures = failuresInARow.merge(comicId, 1, Integer::sum);
        if (failures >= maxConsecutiveFailures) {
            stoppedComics.add(comicId);
            log.warn("Backfill of {} failed {} times in a row, the last at {}; leaving its other strips until the next run", task.comic().getName(), failures,
                    task.target());
        }
    }

    private void noteSourceResponse(String source, ComicDownloadResult result, BackfillStrategy strategy) {
        if (result.isRateLimited()) {
            log.warn("Source {} rate limited backfill (HTTP 429); skipping its remaining backfill tasks", source);
            stopSource(source, strategy);
            return;
        }
        if (!result.isBlocked()) {
            blockedInARow.remove(source);
            return;
        }
        int blocked = blockedInARow.merge(source, 1, Integer::sum);
        if (blocked >= DownloaderConstants.BLOCKED_IN_A_ROW_TO_STOP_SOURCE) {
            log.warn("Source {} refused {} backfill downloads in a row (HTTP 403); skipping its remaining backfill tasks", source, blocked);
            stopSource(source, strategy);
        }
    }

    private void stopSource(String source, BackfillStrategy strategy) {
        stoppedSources.add(source);
        strategy.sourceStopped(source);
    }

    private static ComicDownloadResult failedResult(BackfillTask task, String message) {
        ComicDownloadRequest.ComicDownloadRequestBuilder request = ComicDownloadRequest.builder()
                .comicId(task.comic().getId())
                .comicName(task.comic().getName())
                .source(task.comic().getSource())
                .sourceIdentifier(task.comic().getSourceIdentifier());
        if (task instanceof DateBackfillTask(var _, var date)) {
            request.date(date);
        }
        return ComicDownloadResult.failure(request.build(), message, FailureKind.ERROR);
    }
}
