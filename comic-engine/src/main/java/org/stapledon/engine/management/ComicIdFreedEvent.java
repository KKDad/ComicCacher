package org.stapledon.engine.management;

/**
 * Whatever is kept under this comic id belongs to a comic that is gone, so drop it. Published when a comic is deleted, and again before a new comic is
 * given an id, since it can be one a deleted comic had. Handled on the publishing thread; a listener must not throw or call {@link ComicRecordService}.
 */
public record ComicIdFreedEvent(int comicId) {
}
