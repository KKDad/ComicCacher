package org.stapledon.engine.storage;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ImageHashRecord;
import org.stapledon.common.util.JsonStateFile;
import org.stapledon.common.util.NfsFileOperations;

/**
 * Repository for managing image hash records used in duplicate detection.
 * Hash data is stored per-comic/per-year in JSON files named
 * "image-hashes.json".
 * Example: cache/AdamAtHome/2025/image-hashes.json
 *
 * Uses an in-memory cache for performance - loaded on first access per
 * comic/year.
 *
 * While a hash file can't be read, its records are kept in memory only (DuplicateHashCacheService rebuilds them from the images). Once it can,
 * they are added to the file's records.
 */
@Slf4j
@ToString
@Repository
public class DuplicateImageHashRepository {

    private static final String HASH_FILE_NAME = "image-hashes.json";

    private final Gson gson;

    private final CacheProperties cacheProperties;

    /**
     * In-memory cache of loaded hash records: key is "comicId:year", value is hash
     * map.
     */
    private final Map<String, Map<String, ImageHashRecord>> cache = new ConcurrentHashMap<>();
    /** Cache keys whose last rebuild missed images it could not read. Not saved until a complete rebuild. */
    private final Set<String> incomplete = ConcurrentHashMap.newKeySet();

    private final Map<Path, JsonStateFile<Map<String, ImageHashRecord>>> hashFiles = new ConcurrentHashMap<>();

    public DuplicateImageHashRepository(@Qualifier("gsonWithLocalDate") Gson gson, CacheProperties cacheProperties) {
        this.gson = gson;
        this.cacheProperties = cacheProperties;
    }

    /**
     * Finds an image hash record by hash value for a specific comic and year.
     */
    public Optional<ImageHashRecord> findByHash(int comicId, String comicName, int year, String hash) {
        Map<String, ImageHashRecord> yearHashes = loadHashes(comicId, comicName, year);
        return Optional.ofNullable(yearHashes.get(hash));
    }

    /**
     * Adds a new hash record for a comic image.
     * Updates both the in-memory cache and the JSON file.
     * Returns false when only the in-memory cache holds the record because the file could not be written.
     */
    public boolean addHash(int comicId, String comicName, int year, ImageHashRecord record) {
        Map<String, ImageHashRecord> yearHashes = loadHashes(comicId, comicName, year);

        // Add to cache
        yearHashes.put(record.getHash(), record);

        // Persist to disk
        return saveHashes(comicId, comicName, year, yearHashes);
    }

    /**
     * Loads all hash records for a specific comic and year.
     * Returns from cache if available, otherwise loads from disk, trying again when the last read failed.
     */
    public Map<String, ImageHashRecord> loadHashes(int comicId, String comicName, int year) {
        JsonStateFile<Map<String, ImageHashRecord>> hashFile = getHashFile(comicId, comicName, year);
        return cache.compute(getCacheKey(comicId, year), (key, cached) -> {
            if (cached != null && !hashFile.isUnreadable()) {
                return cached;
            }
            Map<String, ImageHashRecord> inMemory = Optional.ofNullable(cached).orElseGet(ConcurrentHashMap::new);
            try {
                Map<String, ImageHashRecord> hashes = hashFile.read().orElseGet(ConcurrentHashMap::new);
                log.debug("Loaded {} hash records for comic {} year {}", hashes.size(), comicName, year);
                hashes.putAll(inMemory);
                return hashes;
            } catch (IOException _) {
                return inMemory;
            }
        });
    }

    private Map<String, ImageHashRecord> parse(String json) {
        return Optional.ofNullable(gson.fromJson(json, new TypeToken<Map<String, ImageHashRecord>>() {
        })).map(ConcurrentHashMap::new).orElse(null);
    }

    /**
     * Saves hash records to disk for a specific comic and year. Returns false when they are only in memory.
     */
    private boolean saveHashes(int comicId, String comicName, int year, Map<String, ImageHashRecord> hashes) {
        if (isIncomplete(comicId, year)) {
            return false;
        }
        JsonStateFile<Map<String, ImageHashRecord>> hashFile = getHashFile(comicId, comicName, year);
        if (hashFile.isUnreadable()) {
            return false;
        }
        try {
            hashFile.write(gson.toJson(hashes));
            log.debug("Saved {} hash records for comic {} year {}", hashes.size(), comicName, year);
            return true;
        } catch (IOException e) {
            log.error("Failed to save the hash file for comic {} year {}", comicName, year, e);
            return false;
        }
    }

    /**
     * Gets the hash JSON file.
     */
    private JsonStateFile<Map<String, ImageHashRecord>> getHashFile(int comicId, String comicName, int year) {
        return hashFiles.computeIfAbsent(getYearDirectory(comicId, comicName, year).resolve(HASH_FILE_NAME), path -> new JsonStateFile<>(path, this::parse));
    }

    private String getComicNameParsed(int comicId, String comicName) {
        return new ComicIdentifier(comicId, comicName).getDirectoryName();
    }

    /**
     * Creates a cache key from comic ID and year.
     */
    private String getCacheKey(int comicId, int year) {
        return comicId + ":" + year;
    }

    /**
     * Gets the year directory for a comic.
     */
    public Path getYearDirectory(int comicId, String comicName, int year) {
        String comicNameParsed = getComicNameParsed(comicId, comicName);
        return NfsFileOperations.resolvePath(cacheProperties.getLocation(), comicNameParsed, String.valueOf(year));
    }

    /**
     * Replaces all hashes for a comic/year (used for rebuilding cache). When they are not {@code complete}, because some images could not be read, they
     * are only used from memory until a complete rebuild: a saved file is taken to cover every image.
     */
    public void replaceHashes(int comicId, String comicName, int year, Map<String, ImageHashRecord> hashes, boolean complete) {
        String cacheKey = getCacheKey(comicId, year);
        if (complete) {
            incomplete.remove(cacheKey);
        } else {
            incomplete.add(cacheKey);
        }
        cache.put(cacheKey, new ConcurrentHashMap<>(hashes));
        saveHashes(comicId, comicName, year, hashes);
    }

    /**
     * True when the last rebuild could not read every image, so the hashes need building again.
     */
    public boolean isIncomplete(int comicId, int year) {
        return incomplete.contains(getCacheKey(comicId, year));
    }

    /**
     * Drops the hashes held in memory for a comic, every year of them.
     */
    public void invalidateCache(int comicId) {
        cache.keySet().removeIf(key -> key.startsWith(comicId + ":"));
        incomplete.removeIf(key -> key.startsWith(comicId + ":"));
    }
}
