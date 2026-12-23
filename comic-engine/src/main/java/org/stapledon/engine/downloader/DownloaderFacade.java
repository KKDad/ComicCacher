package org.stapledon.engine.downloader;

import java.io.IOException;
import java.time.LocalDate;
import java.util.Optional;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;

/**
 * Facade interface for downloading comic images from various sources.
 * Picks the strategy registered for a comic's source, and records each attempt in the retrieval status.
 */
public interface DownloaderFacade {

    /**
     * Downloads a comic image for the specified request.
     */
    ComicDownloadResult downloadStrip(ComicDownloadRequest request);

    /**
     * Downloads a specific strip by number for an indexed comic.
     */
    ComicDownloadResult downloadStrip(Comic comic, int stripNumber);

    /**
     * Downloads a comic avatar image for the specified comic.
     */
    Optional<byte[]> downloadAvatar(int comicId, String comicName, String source, String sourceIdentifier);

    /**
     * Downloads the latest strip for an indexed comic.
     */
    ComicDownloadResult downloadLatestStrip(Comic comic);

    /**
     * Checks whether the strategy registered for the given source is an indexed comic strategy.
     */
    boolean isIndexedSource(String source);

    /**
     * The source's {@link DailyComicDownloaderStrategy#releaseDelayDays()}; zero for any other source.
     */
    int releaseDelayDays(String source);

    /**
     * The source's {@link DailyComicDownloaderStrategy#isHeldBack}; false for any other source.
     *
     * @throws IOException if the source can't be asked
     */
    boolean isHeldBack(String source, LocalDate date) throws IOException;

    /**
     * The source's {@link IndexedComicDownloaderStrategy#runEnded()}; false for any other source.
     */
    boolean hasRunEnded(String source);

    /**
     * The source's {@link IndexedComicDownloaderStrategy#movesTakenDates()}; false for any other source.
     */
    boolean movesTakenDates(String source);

    /**
     * The source's {@link IndexedComicDownloaderStrategy#publishesIrregularly()}; false for any other source.
     */
    boolean publishesIrregularly(String source);

    /**
     * The source's {@link IndexedComicDownloaderStrategy#latestStripNumber()}; empty for any other source.
     */
    Optional<Integer> latestStripNumber(String source);

    /**
     * Registers a new comic downloader strategy for a specific source.
     */
    void registerDownloaderStrategy(String source, ComicDownloaderStrategy strategy);
}