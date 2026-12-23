package org.stapledon.engine.downloader;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadResult;

import java.util.Optional;

/**
 * Strategy interface for downloading strip-number-based (indexed) comics.
 * Implementations handle sources where strips are identified by sequential numbers
 * and the source's response gives the actual publication date
 * (such as Freefall).
 */
public interface IndexedComicDownloaderStrategy extends ComicDownloaderStrategy {

    /**
     * Downloads the latest (most recent) strip for the given comic.
     * The strategy discovers the strip number and actual date from the source.
     */
    ComicDownloadResult downloadLatestStrip(Comic comic);

    /**
     * Downloads a specific strip by its number.
     * The strategy discovers the actual date from the source's response.
     */
    ComicDownloadResult downloadStrip(Comic comic, int stripNumber);

    /**
     * Whether the comic has finished, so no newer strip will ever be published.
     */
    default boolean runEnded() {
        return false;
    }

    /**
     * Whether a strip whose date is taken by another one is stored under the nearest earlier free day, for a source that can give two strips one date.
     * Otherwise it isn't stored. Needs numbers that stay with their strip, as they tell a stored strip from a new one.
     */
    default boolean movesTakenDates() {
        return false;
    }

    /**
     * Whether new strips come months apart with no pattern, so the age of the newest one says nothing about whether something is wrong.
     */
    default boolean publishesIrregularly() {
        return false;
    }

    /**
     * The newest strip's number, for a source that can tell it for much less than downloading the strip; empty when it can't.
     */
    default Optional<Integer> latestStripNumber() {
        return Optional.empty();
    }
}
