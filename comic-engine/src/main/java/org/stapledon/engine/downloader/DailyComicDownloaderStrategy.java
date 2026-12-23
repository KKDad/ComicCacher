package org.stapledon.engine.downloader;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;

import java.io.IOException;
import java.time.LocalDate;

/**
 * Strategy interface for downloading date-based comics.
 * Implementations handle sources where each strip maps directly to a date URL
 * (such as GoComics).
 */
public interface DailyComicDownloaderStrategy extends ComicDownloaderStrategy {

    /**
     * Downloads a comic strip based on the provided request.
     */
    ComicDownloadResult downloadStrip(ComicDownloadRequest request);

    /**
     * How many days after a strip's date the source may still keep it from the public. The daily download doesn't ask for a newer date, and the health
     * report doesn't expect one. Zero for a source that publishes on the day.
     */
    default int releaseDelayDays() {
        return 0;
    }

    /**
     * Whether the source lists a strip for this date but still keeps it from the public. The backfill asks before it picks a date within
     * {@link #releaseDelayDays()}, so an answer should cost far less than a strip.
     *
     * @throws IOException if the source can't be asked
     */
    default boolean isHeldBack(LocalDate date) throws IOException {
        return false;
    }
}
