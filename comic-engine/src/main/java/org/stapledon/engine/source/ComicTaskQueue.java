package org.stapledon.engine.source;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.task.TaskRejectedException;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.util.LogContext;
import org.stapledon.engine.management.ComicRecordService;

/**
 * One kind of background work on configured comics: queues it on a shared executor, at most once per comic at a time. Each service that queues work has
 * its own, so an avatar and a start can be pending for the same comic.
 */
@Slf4j
@RequiredArgsConstructor
class ComicTaskQueue {

    private final Executor executor;
    private final ComicRecordService comics;

    private final Set<Integer> pending = ConcurrentHashMap.newKeySet();

    /**
     * True while work for this comic is queued or running.
     */
    boolean isPending(int comicId) {
        return pending.contains(comicId);
    }

    /**
     * Queues {@code work} for a comic, unless some is pending already. Returns false when the executor's queue is full.
     */
    boolean submit(int comicId, Runnable work) {
        if (!pending.add(comicId)) {
            return true;
        }
        try {
            executor.execute(() -> {
                try (var _ = MDC.putCloseable(LogContext.COMIC, comics.getComic(comicId).map(ComicItem::getName).orElse("#" + comicId))) {
                    work.run();
                } catch (RuntimeException e) {
                    log.error("Background source work for comic {} failed", comicId, e);
                } finally {
                    pending.remove(comicId);
                }
            });
            return true;
        } catch (TaskRejectedException e) {
            pending.remove(comicId);
            log.warn("Catalog work queue is full; dropped background work for comic {}", comicId);
            return false;
        }
    }
}
