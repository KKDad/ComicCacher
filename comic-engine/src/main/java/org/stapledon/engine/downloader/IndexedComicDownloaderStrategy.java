package org.stapledon.engine.downloader;

import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicItem;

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
    ComicDownloadResult downloadLatestStrip(ComicItem comic);

    /**
     * Downloads a specific strip by its number.
     * The strategy discovers the actual date from the source's response.
     */
    ComicDownloadResult downloadStrip(ComicItem comic, int stripNumber);
}
