package org.stapledon.common.service;

import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.SaveResult;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Facade interface for all comic storage related operations.
 * This facade abstracts all filesystem operations related to comic storage,
 * creating a clean separation between storage concerns and business logic.
 */
public interface ComicStorageFacade {
    // Basic file operations

    /**
     * Saves a comic strip image with detailed result information.
     * <p>
     * Implementations provide validation, duplicate detection, metadata capture,
     * and index updates.
     * </p>
     */
    SaveResult saveComicStripWithResult(ComicIdentifier comic, LocalDate date, ComicSaveData data);

    boolean saveAvatar(ComicIdentifier comic, byte[] imageData);

    Optional<ImageDto> getComicStrip(ComicIdentifier comic, LocalDate date);

    /**
     * A strip's date, size, transcript and alt text, without its image data: what a GraphQL strip needs, read from the metadata sidecar
     * instead of the image.
     */
    Optional<ImageDto> getComicStripInfo(ComicIdentifier comic, LocalDate date);

    Optional<ImageDto> getAvatar(ComicIdentifier comic);

    /**
     * Whether the comic has an avatar on disk, without reading it.
     */
    boolean avatarExists(ComicIdentifier comic);

    // Navigation operations
    Optional<LocalDate> getNextDateWithComic(ComicIdentifier comic, LocalDate fromDate);

    Optional<LocalDate> getPreviousDateWithComic(ComicIdentifier comic, LocalDate fromDate);

    Optional<LocalDate> getNewestDateWithComic(ComicIdentifier comic);

    Optional<LocalDate> getOldestDateWithComic(ComicIdentifier comic);

    // Date index operations

    /**
     * Gets all available dates for a comic, sorted in ascending order.
     */
    List<LocalDate> getAvailableDates(ComicIdentifier comic);

    // Management operations
    boolean comicStripExists(ComicIdentifier comic, LocalDate date);

    /**
     * Removes everything stored for a comic, and what is held in memory for its id. True when nothing is left, including when nothing was stored; false
     * when the comic could not be removed, in which case all of it is still there.
     */
    boolean deleteComic(ComicIdentifier comic);

    Path getCacheRoot();

}
