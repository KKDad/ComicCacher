package org.stapledon.engine.validation;

import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.HashAlgorithm;
import org.stapledon.common.dto.ImageHashRecord;
import org.stapledon.common.service.ImageHasher;
import org.stapledon.engine.storage.DuplicateImageHashRepository;

/**
 * Service for managing duplicate hash cache, including backfilling existing
 * images
 * and rebuilding cache when hash algorithm changes.
 */
@Slf4j
@ToString
@Service
@RequiredArgsConstructor
public class DuplicateHashCacheService {

    private final DuplicateImageHashRepository hashRepository;
    private final ImageHasherFactory imageHasherFactory;
    private final CacheProperties cacheProperties;

    /**
     * Loads hashes for a comic/year, with automatic backfill and algorithm change
     * detection.
     */
    public Map<String, ImageHashRecord> loadHashesWithBackfill(int comicId, String comicName, int year) {
        Map<String, ImageHashRecord> hashes = hashRepository.loadHashes(comicId, comicName, year);

        // Check if cache needs rebuilding (algorithm changed or empty)
        boolean needsRebuild = false;
        String rebuildReason = null;

        if (hashRepository.isIncomplete(comicId, year)) {
            needsRebuild = true;
            rebuildReason = "some images could not be read last time";
        } else if (hashes.isEmpty()) {
            // Check if there are existing images to backfill
            Path yearDir = hashRepository.getYearDirectory(comicId, comicName, year);
            if (Files.isDirectory(yearDir)) {
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(yearDir, "*.png")) {
                    int imageCount = 0;
                    for (Path ignored : stream) {
                        imageCount++;
                    }
                    if (imageCount > 0) {
                        needsRebuild = true;
                        rebuildReason = "empty cache with existing images";
                        log.info("No existing hash file for comic {} year {}, found {} images to backfill",
                                comicName, year, imageCount);
                    }
                } catch (IOException e) {
                    log.warn("Failed to check for existing images for {} year {}", comicName, year, e);
                }
            }
        } else {
            // Check if algorithm changed
            HashAlgorithm currentAlgorithm = cacheProperties.getHashAlgorithm();
            Optional<HashAlgorithm> existingAlgorithm = hashes.values().stream()
                    .map(ImageHashRecord::getAlgorithm)
                    .filter(Objects::nonNull)
                    .findFirst();

            if (existingAlgorithm.isPresent() && !existingAlgorithm.get().equals(currentAlgorithm)) {
                needsRebuild = true;
                rebuildReason = String.format("algorithm changed from %s to %s",
                        existingAlgorithm.get(), currentAlgorithm);
                log.warn("Hash algorithm changed from {} to {} for {} year {}, rebuilding cache",
                        existingAlgorithm.get(), currentAlgorithm, comicName, year);
            }
        }

        if (needsRebuild) {
            log.info("Rebuilding hash cache for {} year {}: {}", comicName, year, rebuildReason);
            Backfill backfill = backfillExistingImages(comicId, comicName, year);
            hashes = backfill.hashes();
            hashRepository.replaceHashes(comicId, comicName, year, hashes, backfill.complete());
        }

        return hashes;
    }

    /**
     * The hashes of a year's images. Not {@code complete} when the storage failed to return some of them, which a later attempt may read; an image that
     * can't be hashed never will be, so it doesn't count.
     */
    private record Backfill(Map<String, ImageHashRecord> hashes, boolean complete) {
    }

    /**
     * Backfills hash records from existing image files in the directory.
     */
    private Backfill backfillExistingImages(int comicId, String comicName, int year) {
        Map<String, ImageHashRecord> hashes = new ConcurrentHashMap<>();
        Path yearDir = hashRepository.getYearDirectory(comicId, comicName, year);

        if (!Files.isDirectory(yearDir)) {
            log.debug("No year directory exists for {} year {}", comicName, year);
            return new Backfill(hashes, true);
        }

        ImageHasher hasher = imageHasherFactory.getImageHasher();
        int backfilled = 0;
        int failed = 0;
        boolean complete = true;

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(yearDir, "*.png")) {
            for (Path imageFile : stream) {
                try {
                    // Extract date from filename (yyyy-MM-dd.png)
                    String filename = imageFile.getFileName().toString();
                    String dateStr = filename.substring(0, filename.lastIndexOf('.'));
                    LocalDate date = LocalDate.parse(dateStr);

                    // Read image and calculate hash
                    byte[] imageData = Files.readAllBytes(imageFile);
                    String hash = hasher.calculateHash(imageData);

                    if (hash != null) {
                        ImageHashRecord record = ImageHashRecord.builder()
                                .hash(hash)
                                .date(date)
                                .filePath(imageFile.toAbsolutePath().toString())
                                .algorithm(cacheProperties.getHashAlgorithm())
                                .build();

                        hashes.put(hash, record);
                        backfilled++;
                        log.debug("Backfilled hash for {} on {}: {}", comicName, date, hash);
                    } else {
                        log.warn("Failed to calculate hash for {}", filename);
                        failed++;
                    }
                } catch (IOException e) {
                    log.warn("Could not read {} to backfill its hash: {}", imageFile, e.toString());
                    failed++;
                    complete = false;
                } catch (Exception e) {
                    log.warn("Failed to backfill hash for {}", imageFile, e);
                    failed++;
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            log.error("Failed to read directory {}", yearDir.toAbsolutePath(), e);
            complete = false;
        }

        log.info("Backfilled {} hashes for {} year {} ({} successful, {} failed)",
                backfilled, comicName, year, backfilled, failed);

        return new Backfill(hashes, complete);
    }

    /**
     * Finds an existing hash record for a comic/year.
     * Ensures cache is loaded with backfill before searching.
     */
    public Optional<ImageHashRecord> findByHash(int comicId, String comicName, int year, String hash) {
        // Ensure cache is loaded with backfill
        loadHashesWithBackfill(comicId, comicName, year);
        return hashRepository.findByHash(comicId, comicName, year, hash);
    }

    /**
     * Drops the hashes held in memory for a comic (e.g., when it is deleted).
     */
    public void invalidateCache(int comicId) {
        hashRepository.invalidateCache(comicId);
    }

    /**
     * Adds an image to the hash cache after it has been saved to disk.
     * Calculates hash from image data and creates a hash record.
     */
    public void addImageToCache(int comicId, String comicName, LocalDate date,
            byte[] imageData, String filePath) {
        ImageHasher hasher = imageHasherFactory.getImageHasher();
        String hash = hasher.calculateHash(imageData);

        if (hash != null) {
            ImageHashRecord record = ImageHashRecord.builder()
                    .hash(hash)
                    .date(date)
                    .filePath(filePath)
                    .algorithm(cacheProperties.getHashAlgorithm())
                    .build();

            int year = date.getYear();
            if (hashRepository.addHash(comicId, comicName, year, record)) {
                log.debug("Added hash record for {} on {} to cache (hash: {})", comicName, date, hash);
            } else {
                log.warn("Hash record for {} on {} is only in memory; the hash file could not be written", comicName, date);
            }
        } else {
            log.warn("Failed to calculate hash for {} on {}, not adding to cache", comicName, date);
        }
    }
}
