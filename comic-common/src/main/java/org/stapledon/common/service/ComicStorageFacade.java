package org.stapledon.common.service;

import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.FolderMoveResult;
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
    SaveResult saveStrip(ComicIdentifier comic, LocalDate date, ComicSaveData data);

    boolean saveAvatar(ComicIdentifier comic, byte[] imageData);

    Optional<ImageDto> getStrip(ComicIdentifier comic, LocalDate date);

    /**
     * One image of a strip by its number, counted from 1.
     */
    Optional<ImageDto> getStripImage(ComicIdentifier comic, LocalDate date, int number);

    /**
     * A strip's date, size, transcript and alt text, without its image data: what a GraphQL strip needs, read from the metadata sidecar
     * instead of the image.
     */
    Optional<ImageDto> getStripInfo(ComicIdentifier comic, LocalDate date);

    Optional<ImageDto> getAvatar(ComicIdentifier comic);

    /**
     * Whether the comic has an avatar on disk, without reading it.
     */
    boolean avatarExists(ComicIdentifier comic);

    // Navigation operations
    Optional<LocalDate> getNextStripDate(ComicIdentifier comic, LocalDate fromDate);

    Optional<LocalDate> getPreviousStripDate(ComicIdentifier comic, LocalDate fromDate);

    Optional<LocalDate> getNewestStripDate(ComicIdentifier comic);

    Optional<LocalDate> getOldestStripDate(ComicIdentifier comic);

    // Date index operations

    /**
     * Gets all available dates for a comic, sorted in ascending order.
     */
    List<LocalDate> getAvailableDates(ComicIdentifier comic);

    // Management operations
    boolean stripExists(ComicIdentifier comic, LocalDate date);

    /**
     * Removes everything stored for a comic, and what is held in memory for its id. True when nothing is left, including when nothing was stored; false
     * when the comic could not be removed, in which case all of it is still there.
     */
    boolean deleteComic(ComicIdentifier comic);

    /**
     * Moves a renamed comic's folder, strips and all, from the name it had to the name it has now. The caller holds off writes to the folder meanwhile.
     * A folder already under the new name is left alone: with one under the old name too, nothing is moved.
     */
    FolderMoveResult moveComicFolder(ComicIdentifier from, ComicIdentifier to);

    Path getCacheRoot();

}
