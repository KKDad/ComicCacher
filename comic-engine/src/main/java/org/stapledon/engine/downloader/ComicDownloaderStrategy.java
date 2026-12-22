package org.stapledon.engine.downloader;

import java.util.Optional;

/**
 * Base strategy interface for downloading comics from a specific source.
 * Sub-interfaces define the download method signature appropriate for each comic type.
 *
 * @see DailyComicDownloaderStrategy for date-based comics (such as GoComics)
 * @see IndexedComicDownloaderStrategy for strip-number-based comics (such as Freefall)
 */
public interface ComicDownloaderStrategy {

    /**
     * Returns the source identifier that this strategy handles.
     */
    String getSource();

    /**
     * Downloads the avatar image for a comic.
     */
    Optional<byte[]> downloadAvatar(int comicId, String comicName, String sourceIdentifier);
}