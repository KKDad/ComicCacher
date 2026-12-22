package org.stapledon.engine.management;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.util.LogContext;
import org.stapledon.engine.downloader.DownloaderFacade;

/**
 * Downloads one missing strip again when someone asks. The download is queued on the {@code catalogTaskExecutor}, so a request never waits on a
 * source's throttle.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripRetryService {

    private final ComicRecordService comics;
    private final StripDownloadService stripDownloads;
    private final ComicStorageFacade storageFacade;
    private final DownloaderFacade downloaderFacade;
    @Qualifier("catalogTaskExecutor")
    private final Executor catalogTaskExecutor;
    private final Clock clock;

    private final Set<Key> pending = ConcurrentHashMap.newKeySet();

    /**
     * What became of a retry request.
     */
    public enum Outcome {
        ALREADY_ON_DISK,
        COMIC_NOT_FOUND,
        FUTURE_DATE,
        NO_SOURCE,
        NUMBERED_SOURCE,
        QUEUED,
        QUEUE_FULL
    }

    private record Key(int comicId, LocalDate date) {
    }

    /**
     * Queues a download of the comic's strip for a date. A retry already queued or running is not queued again. Numbered sources are refused: they
     * fetch their latest strip whatever date is asked for.
     */
    public Outcome request(int comicId, LocalDate date) {
        Optional<ComicItem> found = comics.getComic(comicId);
        if (found.isEmpty()) {
            return Outcome.COMIC_NOT_FOUND;
        }
        ComicItem comic = found.get();
        if (date.isAfter(LocalDate.now(clock))) {
            return Outcome.FUTURE_DATE;
        }
        if (comic.getSource() == null || comic.getSource().isEmpty()) {
            return Outcome.NO_SOURCE;
        }
        if (downloaderFacade.isIndexedSource(comic.getSource())) {
            return Outcome.NUMBERED_SOURCE;
        }
        if (storageFacade.comicStripExists(ComicIdentifier.from(comic), date)) {
            return Outcome.ALREADY_ON_DISK;
        }
        Key key = new Key(comicId, date);
        if (!pending.add(key)) {
            return Outcome.QUEUED;
        }
        return submit(key);
    }

    /**
     * Whether a retry of this strip is queued or running.
     */
    public boolean isPending(int comicId, LocalDate date) {
        return pending.contains(new Key(comicId, date));
    }

    private Outcome submit(Key key) {
        try {
            catalogTaskExecutor.execute(() -> {
                try {
                    comics.getComic(key.comicId()).ifPresent(comic -> retry(comic, key.date()));
                } catch (RuntimeException e) {
                    log.error("Retry of comic {} for {} failed", key.comicId(), key.date(), e);
                } finally {
                    pending.remove(key);
                }
            });
            return Outcome.QUEUED;
        } catch (TaskRejectedException _) {
            pending.remove(key);
            log.warn("Work queue is full; dropped the retry of comic {} for {}", key.comicId(), key.date());
            return Outcome.QUEUE_FULL;
        }
    }

    private void retry(ComicItem comic, LocalDate date) {
        try (var _ = MDC.putCloseable(LogContext.COMIC, comic.getName()); var _ = MDC.putCloseable(LogContext.DATE, date.toString())) {
            // Fail fast on a 429: the executor has one thread, which must not sit out a long back-off
            String outcome = stripDownloads.downloadComicForDate(comic, date, true)
                    .map(StripRetryService::describe)
                    .orElse("nothing saved");
            log.info("Strip retry for {} on {}: {}", comic.getName(), date, outcome);
        }
    }

    private static String describe(ComicDownloadResult result) {
        if (result.isSuccessful()) {
            return String.valueOf(result.getSaveOutcome());
        }
        return "failed (" + result.getFailureKind() + "): " + result.getErrorMessage();
    }
}
