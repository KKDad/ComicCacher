package org.stapledon.engine.management;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ComicNavigationResult;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.StripLoaderKey;
import org.stapledon.common.util.Direction;

/**
 * Facade for managing comic operations. This is the highest-level facade in the
 * application,
 * acting as the central coordinator between all other facades.
 */
public interface ManagementFacade {

    /**
     * Gets a list of all available comics.
     */
    List<ComicItem> getAllComics();

    /**
     * Gets a specific comic by its ID.
     */
    Optional<ComicItem> getComic(int comicId);

    /**
     * Gets a specific comic by its name.
     */
    Optional<ComicItem> getComicByName(String comicName);

    /**
     * Creates a new comic with the provided details.
     * Returns the created comic if successful, empty otherwise.
     */
    Optional<ComicItem> createComic(ComicItem comicItem);

    /**
     * Changes a comic: {@code change} gets the comic as it is now and returns it changed, or the same instance to leave it alone. No other write can come
     * between, so base every decision on the comic passed in, not on one read earlier. Keep {@code change} quick: other writes wait for it.
     * Returns the comic as saved, or empty when it doesn't exist.
     */
    Optional<ComicItem> updateComic(int comicId, UnaryOperator<ComicItem> change);

    /**
     * Updates a specific comic by downloading its latest strip.
     * Returns true if the comic was successfully updated, false otherwise.
     */
    boolean updateComic(int comicId);

    /**
     * Updates a specific comic by downloading its latest strip.
     * Returns true if the comic was successfully updated, false otherwise.
     */
    boolean updateComic(String comicName);

    /**
     * Deletes a comic and its strips.
     * Returns false when the comic doesn't exist, or when its strips or its entry in comics.json couldn't be removed; it is then still listed.
     */
    boolean deleteComic(int comicId);

    /**
     * Gets a comic strip for the specified comic in the given direction.
     * Uses the most recent date available if no specific date is provided.
     * Returns a ComicNavigationResult with image data if found, or boundary
     * information if not.
     */
    ComicNavigationResult getComicStrip(int comicId, Direction direction);

    /**
     * Gets a comic strip for the specified comic in the given direction,
     * starting from the specified date.
     * Returns a ComicNavigationResult with image data if found, or boundary
     * information if not.
     */
    ComicNavigationResult getComicStrip(int comicId, Direction direction, LocalDate from);

    /**
     * Gets a comic strip for the specified comic on the exact date requested.
     */
    Optional<ImageDto> getComicStripOnDate(int comicId, LocalDate date);

    /**
     * Gets a comic strip for the specified comic by name on the exact date
     * requested.
     */
    Optional<ImageDto> getComicStripOnDate(String comicName, LocalDate date);

    /**
     * Gets a comic strip for the specified comic on the exact date requested,
     * including navigation boundaries (previous/next dates).
     * This differs from getComicStripOnDate which returns only the image data
     * without navigation information.
     */
    ComicNavigationResult getComicStripWithNavigation(int comicId, LocalDate date);

    /**
     * Batch loads comic strips with navigation info for multiple keys.
     * More efficient than individual calls when loading multiple strips.
     * This method groups requests by comic and processes them efficiently.
     */
    Map<StripLoaderKey, ComicNavigationResult> getComicStripsWithNavigation(Set<StripLoaderKey> keys);

    /**
     * Gets the avatar image for the specified comic.
     */
    Optional<ImageDto> getAvatar(int comicId);

    /**
     * Gets the avatar image for the specified comic by name.
     */
    Optional<ImageDto> getAvatar(String comicName);

    /**
     * Updates all comics by downloading the latest strips.
     * Returns true if all comics were successfully updated, false otherwise.
     */
    boolean updateAllComics();

    /**
     * Updates all comics by downloading strips for the specified date.
     * Downloads and saves each comic strip to disk.
     */
    List<ComicDownloadResult> updateComicsForDate(LocalDate date);

    /**
     * Updates comics by downloading strips for the specified date, filtered by source.
     * When sourceFilter is null or "ALL", downloads from all sources (same as {@link #updateComicsForDate(LocalDate)}).
     */
    List<ComicDownloadResult> updateComicsForDate(LocalDate date, String sourceFilter);

    /**
     * Downloads and saves a specific comic strip for the specified date.
     * This is more efficient for backfill operations where the comic is already
     * known and pre-validated, as it bypasses the full comics list iteration.
     */
    default Optional<ComicDownloadResult> downloadComicForDate(ComicItem comic, LocalDate date) {
        return downloadComicForDate(comic, date, false);
    }

    /**
     * Downloads and saves a specific comic strip for the specified date. The result's {@code saveOutcome} says whether the image was saved or skipped as a
     * duplicate of another date. With {@code failFastOnRateLimit}, an HTTP 429 fails at once (the source still backs off) instead of being retried. Returns
     * empty if the strip was already cached, the comic has no source, or the save failed.
     */
    Optional<ComicDownloadResult> downloadComicForDate(ComicItem comic, LocalDate date, boolean failFastOnRateLimit);

    /**
     * Downloads and saves the latest strip for an indexed comic.
     * This is used by the daily download job for indexed comics.
     */
    Optional<ComicDownloadResult> downloadLatestIndexedComic(ComicItem comic);

    /**
     * Downloads and saves a specific strip by number for an indexed comic.
     * This is used by the backfill job for indexed comics.
     */
    Optional<ComicDownloadResult> downloadComicByStripNumber(ComicItem comic, int stripNumber);

    /**
     * Refreshes the comic list from storage and configuration.
     * This ensures that the in-memory comic list matches the persisted state.
     */
    void refreshComicList();

    /**
     * Purges old comic images that are older than the specified number of days.
     * Returns true if the purge was successful, false otherwise.
     */
    boolean purgeOldImages(int daysToKeep);

    /**
     * Gets a window of strips centered on a date.
     * Returns up to `before` older strips + the center strip + up to `after` newer strips,
     * in chronological order.
     */
    List<ComicNavigationResult> getStripWindow(int comicId, LocalDate center, int before, int after);

    /**
     * Gets a random available date for the specified comic.
     */
    Optional<LocalDate> getRandomDate(int comicId);

    /**
     * Gets the newest date with a comic strip for the specified comic.
     */
    Optional<LocalDate> getNewestDateWithComic(int comicId);

    /**
     * Gets the oldest date with a comic strip for the specified comic.
     */
    Optional<LocalDate> getOldestDateWithComic(int comicId);

    /**
     * Gets retrieval records for a specific comic.
     */
    List<ComicRetrievalRecord> getRetrievalRecords(String comicName, int limit);

    /**
     * Gets retrieval summary statistics.
     */
    Map<String, Object> getRetrievalSummary(LocalDate fromDate, LocalDate toDate);

    /**
     * Purges old retrieval records.
     */
    int purgeOldRetrievalRecords(int daysToKeep);

    /**
     * Downloads missing avatars for all comics that have a source configured
     * but no avatar on disk. Updates the avatarAvailable flag accordingly.
     */
    int downloadMissingAvatars();

    /**
     * Downloads one comic's avatar from its source (throttled like any source request) and saves it.
     */
    boolean fetchAvatar(int comicId);

    /**
     * Saves already-downloaded, validated image bytes as a comic's avatar and marks it available.
     */
    boolean saveAvatar(int comicId, byte[] imageData);
}