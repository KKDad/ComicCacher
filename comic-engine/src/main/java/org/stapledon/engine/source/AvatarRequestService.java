package org.stapledon.engine.source;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.concurrent.Executor;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.engine.management.ComicAvatarService;
import org.stapledon.engine.management.ComicRecordService;

/**
 * Fetches a configured comic's avatar when the Sources page asks for one, from its catalog thumbnail or its source. Queued on the
 * {@code catalogTaskExecutor}, so the request never waits on a source's throttle.
 */
@Slf4j
@Service
public class AvatarRequestService {

    private final SourceRegistry sources;
    private final ComicRecordService comics;
    private final ComicAvatarService avatars;
    private final CatalogThumbnailService thumbnails;
    private final ComicTaskQueue queue;

    /**
     * Queues requested avatars on {@code executor}.
     */
    public AvatarRequestService(SourceRegistry sources, ComicRecordService comics, ComicAvatarService avatars, CatalogThumbnailService thumbnails,
            @Qualifier("catalogTaskExecutor") Executor executor) {
        this.sources = sources;
        this.comics = comics;
        this.avatars = avatars;
        this.thumbnails = thumbnails;
        this.queue = new ComicTaskQueue(executor, comics);
    }

    /**
     * True while an avatar download for this comic is queued or running.
     */
    public boolean isAvatarPending(int comicId) {
        return queue.isPending(comicId);
    }

    /**
     * Queues an avatar download for a configured comic. Uses the cached catalog thumbnail when there is one, so no request is made. Returns false
     * when the comic doesn't exist or the queue is full.
     */
    public boolean requestAvatar(int comicId) {
        if (comics.getComic(comicId).isEmpty()) {
            return false;
        }
        return queue.submit(comicId, () -> fetchAvatar(comicId));
    }

    private void fetchAvatar(int comicId) {
        Optional<ComicItem> comic = comics.getComic(comicId);
        if (comic.isEmpty()) {
            return;
        }
        Optional<ComicSource> source = sources.find(comic.get().getSource());
        Optional<CatalogThumbnailService.Thumbnail> thumbnail = source.flatMap(s -> thumbnails.load(s.id(), s.identifierFor(comic.get())));
        if (thumbnail.isPresent() && avatars.saveAvatar(comicId, thumbnail.get().data())) {
            log.info("Avatar for {} copied from its catalog thumbnail", comic.get().getName());
            return;
        }
        avatars.fetchAvatar(comicId);
    }
}
