package org.stapledon.engine.downloader;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;

/**
 * Strategy interface for downloading date-based comics.
 * Implementations handle sources where each strip maps directly to a date URL
 * (such as GoComics).
 */
public interface DailyComicDownloaderStrategy extends ComicDownloaderStrategy {

    /**
     * Downloads a comic strip based on the provided request.
     */
    ComicDownloadResult downloadComic(ComicDownloadRequest request);
}
