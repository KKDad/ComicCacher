package org.stapledon.engine.storage;

import com.google.gson.Gson;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.util.JsonStateFile;
import org.stapledon.common.util.NfsFileOperations;

/**
 * Records which strip numbers of an indexed comic were downloaded, in {@code downloaded-strips.json}, so backfill knows which are missing.
 * <p>
 * Nothing else records them: while the file can't be read, new numbers are kept in memory, and they are added to its content once it can.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripNumberIndexService {
    public static final String INDEX_FILENAME = "downloaded-strips.json";

    @Qualifier("gsonWithLocalDate")
    private final Gson gson;
    private final CacheProperties cacheProperties;

    // Keyed by index file as well as id: whatever still asks under a renamed comic's old name then can't leave an empty set for the new one
    private record CacheKey(int comicId, Path file) {
    }

    private final Map<CacheKey, Set<Integer>> cache = new ConcurrentHashMap<>();
    private final Map<Path, JsonStateFile<int[]>> indexFiles = new ConcurrentHashMap<>();
    private final Map<Integer, ReentrantLock> comicLocks = new ConcurrentHashMap<>();

    private ReentrantLock getLock(int comicId) {
        return comicLocks.computeIfAbsent(comicId, _ -> new ReentrantLock());
    }

    /**
     * Returns the set of downloaded strip numbers for an indexed comic.
     * Loads from disk on first access and caches in memory. While the file can't be read, it holds only the numbers recorded since, and every
     * call tries the file again.
     */
    public Set<Integer> getDownloadedStripNumbers(int comicId, String comicName) {
        JsonStateFile<int[]> indexFile = getIndexFile(comicId, comicName);
        return cache.compute(new CacheKey(comicId, getIndexPath(comicId, comicName)), (_, cached) -> {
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
     * True when a comic's index was read, so a number missing from {@link #getDownloadedStripNumbers} really isn't downloaded.
     */
    public boolean isReadable(int comicId, String comicName) {
        getDownloadedStripNumbers(comicId, comicName);
        return !getIndexFile(comicId, comicName).isUnreadable();
    }

    /**
     * Records a downloaded strip number in the index.
     */
    public void addStripNumberToIndex(int comicId, String comicName, int stripNumber) {
        addStripNumbersToIndex(comicId, comicName, List.of(stripNumber));
    }

    /**
     * Records downloaded strip numbers in the index, writing it once and only when one is new.
     * Thread-safe: holds the comic's lock to prevent concurrent modification.
     */
    public void addStripNumbersToIndex(int comicId, String comicName, Collection<Integer> stripNumbers) {
        ReentrantLock lock = getLock(comicId);
        lock.lock();
        try {
            Set<Integer> strips = getDownloadedStripNumbers(comicId, comicName);
            JsonStateFile<int[]> indexFile = getIndexFile(comicId, comicName);
            if (indexFile.isUnreadable()) {
                strips.addAll(stripNumbers);
                return;
            }

            if (!strips.containsAll(stripNumbers)) {
                Set<Integer> updated = new TreeSet<>(strips);
                updated.addAll(stripNumbers);
                try {
                    indexFile.write(gson.toJson(updated));
                } catch (IOException e) {
                    log.error("Failed to persist strip index for {}", comicName, e);
                    throw new RuntimeException("Failed to persist strip index to disk", e);
                }
                strips.addAll(stripNumbers);
                log.debug("Added strips {} to index for comic {}", stripNumbers, comicName);
            }
        } finally {
            lock.unlock();
        }
    }

    private JsonStateFile<int[]> getIndexFile(int comicId, String comicName) {
        return indexFiles.computeIfAbsent(getIndexPath(comicId, comicName), file -> new JsonStateFile<>(file, json -> gson.fromJson(json, int[].class)));
    }

    private Path getIndexPath(int comicId, String comicName) {
        return NfsFileOperations.resolvePath(cacheProperties.getLocation(), new ComicIdentifier(comicId, comicName).getDirectoryName(), INDEX_FILENAME);
    }

    /**
     * Forgets a comic's numbers in memory (e.g., when the comic is deleted).
     */
    public void invalidateCache(int comicId) {
        ReentrantLock lock = getLock(comicId);
        lock.lock();
        try {
            cache.keySet().removeIf(key -> key.comicId() == comicId);
        } finally {
            lock.unlock();
        }
    }
}
