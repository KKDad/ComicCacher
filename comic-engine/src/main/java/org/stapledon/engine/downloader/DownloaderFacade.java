package org.stapledon.engine.downloader;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.stapledon.common.dto.ComicConfig;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicItem;

/**
 * Facade interface for downloading comic images from various sources.
 * Picks the strategy registered for a comic's source, and records each attempt in the retrieval status.
 */
public interface DownloaderFacade {

    /**
     * Downloads a comic image for the specified request.
     */
    ComicDownloadResult downloadComic(ComicDownloadRequest request);

    /**
     * Downloads a comic avatar image for the specified comic.
     */
    Optional<byte[]> downloadAvatar(int comicId, String comicName, String source, String sourceIdentifier);

    /**
     * Downloads the comic strips for all comics in the provided configuration for the specified date.
     */
    List<ComicDownloadResult> downloadComicsForDate(ComicConfig config, LocalDate date);

    /**
     * Downloads the latest strip for an indexed comic.
     */
    ComicDownloadResult downloadLatestStrip(ComicItem comic);

    /**
     * Downloads a specific strip by number for an indexed comic.
     */
    ComicDownloadResult downloadStrip(ComicItem comic, int stripNumber);

    /**
     * Checks whether the strategy registered for the given source is an indexed comic strategy.
     */
    boolean isIndexedSource(String source);

    /**
     * Registers a new comic downloader strategy for a specific source.
     */
    void registerDownloaderStrategy(String source, ComicDownloaderStrategy strategy);
}