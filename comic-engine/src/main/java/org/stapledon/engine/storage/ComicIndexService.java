package org.stapledon.engine.storage;

import com.google.gson.Gson;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicDateIndex;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.util.JsonStateFile;
import org.stapledon.common.util.NfsFileOperations;

/**
 * Service to manage a persistent index of available comic dates. This avoids
 * expensive day-by-day directory scans on NFS/RAID storage.
 * <p>
 * The date index can be rebuilt from the images, so a complete scan of them replaces a date index file that is missing, corrupt or can't be read.
 * Nothing else records which strip numbers were downloaded: while that file can't be read, new numbers are kept in memory, and they are added to
 * its content once it can.
 */
@Slf4j
@Service
@lombok.RequiredArgsConstructor
public class ComicIndexService {
    public static final String INDEX_FILENAME = "available-dates.json";
    public static final String STRIP_INDEX_FILENAME = "downloaded-strips.json";

    /** Synology NAS metadata directories - excluded from scanning. */
    private static final String SYNOLOGY_METADATA_PREFIX = "@";

    @Qualifier("gsonWithLocalDate")
    private final Gson gson;
    private final CacheProperties cacheProperties;
    private final Clock clock;

    // In-memory cache of the indexes to avoid repeated disk reads.
    private final Map<Integer, ComicDateIndex> indexCache = new ConcurrentHashMap<>();

    // In-memory cache of downloaded strip numbers for indexed comics.
    private final Map<Integer, Set<Integer>> stripIndexCache = new ConcurrentHashMap<>();

    /** Marker for comics that have been verified as legitimately empty. */
    private final Set<Integer> verifiedEmptyComics = ConcurrentHashMap.newKeySet();

    /** Comics whose images couldn't be scanned, so a long outage logs one error for each. */
    private final Set<Integer> failedScans = ConcurrentHashMap.newKeySet();

    private final Map<Path, JsonStateFile<ComicDateIndex>> dateIndexFiles = new ConcurrentHashMap<>();
    private final Map<Path, JsonStateFile<int[]>> stripIndexFiles = new ConcurrentHashMap<>();

    // Per-comic locks for thread-safe index updates
    private final Map<Integer, ReadWriteLock> comicLocks = new ConcurrentHashMap<>();

    /**
     * Resolves the comic's directory name. Must match the directory the storage facade
     * writes strips to, so both use {@link ComicIdentifier#getDirectoryName()}.
     */
    private String sanitizeComicName(String comicName, int comicId) {
        return new ComicIdentifier(comicId, comicName).getDirectoryName();
    }

    /**
     * Get the lock for a specific comic, creating if necessary.
     */
    private ReadWriteLock getLock(int comicId) {
        return comicLocks.computeIfAbsent(comicId, id -> new ReentrantReadWriteLock());
    }

    /**
     * Get the next available date with a comic strip.
     */
    public Optional<LocalDate> getNextDate(int comicId, String comicName, LocalDate fromDate) {
        ComicDateIndex index = getOrLoadIndex(comicId, comicName);
        if (index == null) {
            return Optional.empty();
        }
        List<LocalDate> dates = index.getAvailableDates();
        if (dates == null || dates.isEmpty()) {
            return Optional.empty();
        }

        int pos = Collections.binarySearch(dates, fromDate);

        // If fromDate is found, the next one is at index + 1
        // If fromDate is NOT found, binarySearch returns (-(insertion point) - 1)
        int nextIndex = pos >= 0 ? pos + 1 : -(pos + 1);

        if (nextIndex < dates.size()) {
            return Optional.of(dates.get(nextIndex));
        }
        return Optional.empty();
    }

    /**
     * Get the previous available date with a comic strip.
     */
    public Optional<LocalDate> getPreviousDate(int comicId, String comicName, LocalDate fromDate) {
        ComicDateIndex index = getOrLoadIndex(comicId, comicName);
        if (index == null) {
            return Optional.empty();
        }
        List<LocalDate> dates = index.getAvailableDates();
        if (dates == null || dates.isEmpty()) {
            return Optional.empty();
        }

        int pos = Collections.binarySearch(dates, fromDate);

        // If found, previous is at index - 1.
        // If not found, pos is (-(insertion point) - 1).
        // Insertion point is the first element greater than the key.
        // We want the element immediately before the insertion point.
        int insertionPoint = pos >= 0 ? pos : -(pos + 1);
        int prevIndex = insertionPoint - 1;

        if (prevIndex >= 0 && prevIndex < dates.size()) {
            return Optional.of(dates.get(prevIndex));
        }
        return Optional.empty();
    }

    /**
     * Get the newest available date for a comic.
     */
    public Optional<LocalDate> getNewestDate(int comicId, String comicName) {
        ComicDateIndex index = getOrLoadIndex(comicId, comicName);
        if (index == null) {
            return Optional.empty();
        }
        List<LocalDate> dates = index.getAvailableDates();
        if (dates == null || dates.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(dates.getLast());
    }

    /**
     * Get the oldest available date for a comic.
     */
    public Optional<LocalDate> getOldestDate(int comicId, String comicName) {
        ComicDateIndex index = getOrLoadIndex(comicId, comicName);
        if (index == null) {
            return Optional.empty();
        }
        List<LocalDate> dates = index.getAvailableDates();
        if (dates == null || dates.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(dates.getFirst());
    }

    /**
     * Get all available dates for a comic, sorted in ascending order.
     */
    public List<LocalDate> getAvailableDates(int comicId, String comicName) {
        ComicDateIndex index = getOrLoadIndex(comicId, comicName);
        if (index == null) {
            return List.of();
        }
        List<LocalDate> dates = index.getAvailableDates();
        if (dates == null || dates.isEmpty()) {
            return List.of();
        }
        return List.copyOf(dates);
    }

    /**
     * Mark a date as available and update the index. Thread-safe: uses write lock
     * to prevent concurrent modification.
     */
    public void addDateToIndex(int comicId, String comicName, LocalDate date) {
        log.debug("addDateToIndex called: comicId={}, comicName={}, date={}", comicId, comicName, date);
        ReadWriteLock lock = getLock(comicId);
        lock.writeLock().lock();
        try {
            ComicDateIndex index = getOrLoadIndexUnsafe(comicId, comicName);
            List<LocalDate> dates = index.getAvailableDates();
            log.debug("Index before update: {} dates", dates.size());

            // Use binary search for O(log n) existence check
            int pos = Collections.binarySearch(dates, date);
            if (pos < 0) {
                // Not found - insert at correct position to maintain sorted order
                int insertionPoint = -(pos + 1);
                List<LocalDate> newDates = new ArrayList<>(dates);
                newDates.add(insertionPoint, date);
                ComicDateIndex updated = withDates(index, newDates);
                try {
                    saveIndex(updated, comicName);
                } catch (IOException e) {
                    log.error("Failed to persist index for {}", comicName, e);
                    throw new RuntimeException("Failed to persist index to disk", e);
                }

                // Only once it is saved: when this fails, the caller deletes the image
                indexCache.put(comicId, updated);

                // Clear verified empty marker since we now have data
                verifiedEmptyComics.remove(comicId);

                log.debug("Added date {} to index for comic {}", date, comicName);
            } else {
                log.debug("Date {} already exists in index at position {}, skipping", date, pos);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Remove a date from the index (e.g., when an image is deleted).
     */
    public void removeDateFromIndex(int comicId, String comicName, LocalDate date) {
        ReadWriteLock lock = getLock(comicId);
        lock.writeLock().lock();
        try {
            ComicDateIndex index = indexCache.get(comicId);
            if (index == null) {
                return;
            }

            List<LocalDate> dates = new ArrayList<>(index.getAvailableDates());
            if (dates.remove(date)) {
                ComicDateIndex updated = withDates(index, dates);
                try {
                    saveIndex(updated, comicName);
                } catch (IOException e) {
                    log.error("Failed to persist index after removing date {} for {}", date, comicName, e);
                    throw new RuntimeException("Failed to persist index to disk", e);
                }
                indexCache.put(comicId, updated);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** A changed copy, so readers of the cached index never see a change that isn't saved. */
    private ComicDateIndex withDates(ComicDateIndex index, List<LocalDate> dates) {
        return ComicDateIndex.builder().comicId(index.getComicId()).comicName(index.getComicName()).availableDates(dates)
                .lastUpdated(LocalDate.now(clock)).build();
    }

    /**
     * Returns the set of downloaded strip numbers for an indexed comic.
     * Loads from disk on first access and caches in memory. While the file can't be read, it holds only the numbers recorded since, and every
     * call tries the file again.
     */
    public Set<Integer> getDownloadedStripNumbers(int comicId, String comicName) {
        JsonStateFile<int[]> indexFile = getStripIndexFile(comicId, comicName);
        return stripIndexCache.compute(comicId, (id, cached) -> {
            if (cached != null && !indexFile.isUnreadable()) {
                return cached;
            }
            Set<Integer> strips = Optional.ofNullable(cached).orElseGet(ConcurrentHashMap::newKeySet);
            try {
                for (int number : indexFile.read().orElseGet(() -> new int[0])) {
                    strips.add(number);
                }
            } catch (IOException _) {
                log.debug("Strip index for {} not loaded; trying again on the next use", comicName);
            }
            return strips;
        });
    }

    /**
     * Records a downloaded strip number in the index.
     * Thread-safe: uses write lock to prevent concurrent modification.
     */
    public void addStripNumberToIndex(int comicId, String comicName, int stripNumber) {
        ReadWriteLock lock = getLock(comicId);
        lock.writeLock().lock();
        try {
            Set<Integer> strips = getDownloadedStripNumbers(comicId, comicName);
            JsonStateFile<int[]> indexFile = getStripIndexFile(comicId, comicName);
            if (indexFile.isUnreadable()) {
                strips.add(stripNumber);
                return;
            }

            if (!strips.contains(stripNumber)) {
                List<Integer> updated = new ArrayList<>(strips);
                updated.add(stripNumber);
                Collections.sort(updated);
                try {
                    indexFile.write(gson.toJson(updated));
                } catch (IOException e) {
                    log.error("Failed to persist strip index for {}", comicName, e);
                    throw new RuntimeException("Failed to persist strip index to disk", e);
                }
                strips.add(stripNumber);
                log.debug("Added strip #{} to index for comic {}", stripNumber, comicName);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    private JsonStateFile<int[]> getStripIndexFile(int comicId, String comicName) {
        Path path = NfsFileOperations.resolvePath(cacheProperties.getLocation(), sanitizeComicName(comicName, comicId), STRIP_INDEX_FILENAME);
        return stripIndexFiles.computeIfAbsent(path, file -> new JsonStateFile<>(file, json -> gson.fromJson(json, int[].class)));
    }

    /**
     * Invalidate the cache for a comic (e.g., when comic is deleted).
     */
    public void invalidateCache(int comicId) {
        ReadWriteLock lock = getLock(comicId);
        lock.writeLock().lock();
        try {
            indexCache.remove(comicId);
            stripIndexCache.remove(comicId);
            verifiedEmptyComics.remove(comicId);
            log.debug("Invalidated cache for comic {}", comicId);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Rebuilds the index by scanning the comic's directory. Does not acquire locks;
     * the caller must hold the write lock. Throws when any part of it can't be read: a partial index would hide strips for good.
     */
    private ComicDateIndex rebuildIndexInternal(int comicId, String comicName) throws IOException {
        String parsedName = sanitizeComicName(comicName, comicId);
        Path comicDir = NfsFileOperations.resolvePath(cacheProperties.getLocation(), parsedName);

        Set<LocalDate> dateSet = new HashSet<>();
        try (DirectoryStream<Path> yearDirs = Files.newDirectoryStream(comicDir, ComicIndexService::isDirectory)) {
            for (Path yearDir : yearDirs) {
                // Skip Synology metadata directories
                if (yearDir.getFileName().toString().startsWith(SYNOLOGY_METADATA_PREFIX)) {
                    continue;
                }

                try (DirectoryStream<Path> images = Files.newDirectoryStream(yearDir, "*.png")) {
                    for (Path image : images) {
                        String name = image.getFileName().toString();
                        try {
                            dateSet.add(LocalDate.parse(name.substring(0, name.lastIndexOf('.'))));
                        } catch (DateTimeParseException e) {
                            log.warn("Skipping invalid file '{}': {}", image, e.getMessage());
                        }
                    }
                }
            }
        } catch (NoSuchFileException _) {
            log.debug("No directory {} for comic {}", comicDir, comicName);
        } catch (DirectoryIteratorException e) {
            throw scanFailed(comicId, comicDir, e.getCause());
        } catch (IOException e) {
            throw scanFailed(comicId, comicDir, e);
        }
        failedScans.remove(comicId);

        List<LocalDate> sortedDates = new ArrayList<>(dateSet);
        Collections.sort(sortedDates);

        return ComicDateIndex.builder()
                .comicId(comicId)
                .comicName(comicName)
                .availableDates(sortedDates)
                .lastUpdated(LocalDate.now(clock))
                .build();
    }

    /** Unlike {@link Files#isDirectory}, throws when it can't tell. */
    private static boolean isDirectory(Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class).isDirectory();
        } catch (NoSuchFileException _) {
            // A temporary file that has since been moved into place
            return false;
        }
    }

    private IOException scanFailed(int comicId, Path comicDir, IOException cause) {
        if (failedScans.add(comicId)) {
            log.error("Can't scan {} to rebuild its date index; trying again on the next use", comicDir, cause);
        }
        return cause;
    }

    private ComicDateIndex getOrLoadIndex(int comicId, String comicName) {
        ReadWriteLock lock = getLock(comicId);

        // First try with read lock (fast path for already-cached case)
        lock.readLock().lock();
        try {
            ComicDateIndex cached = indexCache.get(comicId);
            if (cached != null) {
                return cached;
            }
        } finally {
            lock.readLock().unlock();
        }

        // Need to load/rebuild - acquire write lock
        lock.writeLock().lock();
        try {
            // Double-check after acquiring write lock (another thread may have loaded it)
            ComicDateIndex cached = indexCache.get(comicId);
            if (cached != null) {
                return cached;
            }

            ComicDateIndex index = loadIndex(comicId, comicName);

            // If empty, try to rebuild from filesystem
            if (index.getAvailableDates().isEmpty()) {
                // Check if this comic was already verified as empty
                if (!verifiedEmptyComics.contains(comicId)) {
                    try {
                        index = rebuildIndexInternal(comicId, comicName);
                    } catch (IOException _) {
                        // Not cached, so the next call tries again
                        return index;
                    }

                    // If still empty after rebuild, mark as verified empty
                    if (index.getAvailableDates().isEmpty()) {
                        verifiedEmptyComics.add(comicId);
                        log.debug("Comic {} verified as empty, will not attempt rebuild again", comicName);
                    } else {
                        try {
                            saveIndex(index, comicName);
                        } catch (IOException e) {
                            log.error("Failed to persist rebuilt index for {}", comicName, e);
                        }
                    }
                }
            }

            // Update cache and return
            indexCache.put(comicId, index);
            return index;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Unsafe version for use within write lock (avoids double-locking).
     */
    private ComicDateIndex getOrLoadIndexUnsafe(int comicId, String comicName) {
        ComicDateIndex cached = indexCache.get(comicId);
        if (cached != null) {
            return cached;
        }

        ComicDateIndex index = loadIndex(comicId, comicName);
        if (index.getAvailableDates().isEmpty()) {
            // Call internal method directly — caller already holds the write lock
            // The scan may already have found the date being added, so an index that isn't saved must not be cached
            try {
                index = rebuildIndexInternal(comicId, comicName);
                if (!index.getAvailableDates().isEmpty()) {
                    saveIndex(index, comicName);
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Can't rebuild the date index for " + comicName, e);
            }
        }
        indexCache.put(comicId, index);
        return index;
    }

    /**
     * The index from its file, or an empty one for callers to rebuild from the images.
     */
    private ComicDateIndex loadIndex(int comicId, String comicName) {
        Optional<ComicDateIndex> index;
        try {
            index = getIndexFile(comicId, comicName).read();
        } catch (IOException _) {
            index = Optional.empty();
        }
        return index.orElseGet(() -> ComicDateIndex.builder().comicId(comicId).comicName(comicName).availableDates(new ArrayList<>())
                .lastUpdated(LocalDate.now(clock)).build());
    }

    private ComicDateIndex parseIndex(String json) {
        return Optional.ofNullable(gson.fromJson(json, ComicDateIndex.class))
                .filter(index -> index.getAvailableDates() != null)
                .orElse(null);
    }

    /**
     * Saves the index to disk. It is complete, read from the file or from every image, so it may replace a file that can't be read.
     */
    private void saveIndex(ComicDateIndex index, String comicName) throws IOException {
        Path indexFile = getIndexPath(index.getComicId(), comicName);

        List<LocalDate> dates = index.getAvailableDates();
        String json = gson.toJson(index);
        NfsFileOperations.atomicWrite(indexFile, json);
        log.debug("Saved index {} for {} with {} dates ({} to {})", indexFile, comicName, dates.size(),
                dates.isEmpty() ? "-" : dates.getFirst(), dates.isEmpty() ? "-" : dates.getLast());
    }

    private JsonStateFile<ComicDateIndex> getIndexFile(int comicId, String comicName) {
        return dateIndexFiles.computeIfAbsent(getIndexPath(comicId, comicName), file -> new JsonStateFile<>(file, this::parseIndex));
    }

    private Path getIndexPath(int comicId, String comicName) {
        return NfsFileOperations.resolvePath(cacheProperties.getLocation(), sanitizeComicName(comicName, comicId), INDEX_FILENAME);
    }
}
