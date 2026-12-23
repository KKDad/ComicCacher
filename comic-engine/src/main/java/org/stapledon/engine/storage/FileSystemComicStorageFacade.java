package org.stapledon.engine.storage;

import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.stapledon.common.config.CacheLayout;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.FolderMoveResult;
import org.stapledon.common.dto.DuplicateValidationResult;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.ImageMetadata;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.SaveResult;
import org.stapledon.common.dto.StripImage;
import org.stapledon.common.dto.StripImageData;
import org.stapledon.common.service.AnalysisService;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.service.DuplicateValidationService;
import org.stapledon.common.service.ValidationService;
import org.stapledon.common.util.ImageUtils;
import org.stapledon.common.util.NfsFileOperations;
import org.stapledon.common.util.StorageTimings;
import org.stapledon.engine.validation.DuplicateHashCacheService;

/**
 * Implementation of the Comic Storage Facade that abstracts all filesystem
 * operations related to comic storage.
 */
@Slf4j
@ToString
@Component
@RequiredArgsConstructor
public class FileSystemComicStorageFacade implements ComicStorageFacade {

    private static final String COMBINE_PATH = "%s/%s";
    private static final String AVATAR_FILE = "avatar.png";
    private static final String DELETED_COMIC_PREFIX = "deleted-comic-";
    private static final int MIN_COMIC_WIDTH = 100;
    private static final int MIN_COMIC_HEIGHT = 50;

    private final CacheProperties cacheProperties;
    private final ValidationService imageValidationService;
    private final DuplicateValidationService duplicateValidationService;
    private final DuplicateHashCacheService duplicateHashCacheService;
    private final AnalysisService imageAnalysisService;
    private final ImageMetadataRepository imageMetadataRepository;
    private final ComicIndexService comicIndexService;
    private final StripNumberIndexService stripNumberIndexService;

    @Override
    public SaveResult saveStrip(@lombok.NonNull ComicIdentifier comic,
                                               @lombok.NonNull LocalDate date,
                                               @lombok.NonNull ComicSaveData data) {

        byte[] imageData = data.imageData();

        // Validate image before saving
        ImageValidationResult validation = imageValidationService.validateWithMinDimensions(
                imageData, MIN_COMIC_WIDTH, MIN_COMIC_HEIGHT);

        if (!validation.isValid()) {
            log.error("Refusing to save invalid comic strip for {} on {}: {}",
                    comic.getName(), date, validation.getErrorMessage());
            return SaveResult.validationFailed(validation.getErrorMessage());
        }

        log.info("Saving validated {} image for {} on {}: {}x{} ({} bytes)",
                validation.getFormat(), comic.getName(), date,
                validation.getWidth(), validation.getHeight(), imageData.length);

        // Check for duplicates
        DuplicateValidationResult duplicateCheck = duplicateValidationService.validateNoDuplicate(
                comic.getId(), comic.getName(), date, imageData);

        if (duplicateCheck.isDuplicate()) {
            log.warn("Skipping duplicate image for {} on {}, duplicate of {} (hash: {})",
                    comic.getName(), date, duplicateCheck.getDuplicateDate(), duplicateCheck.getHash());
            return SaveResult.duplicateSkipped(duplicateCheck.getDuplicateDate());
        }

        List<StripImage> extraImages = new ArrayList<>();
        for (StripImageData extra : data.extraImages()) {
            // Part of a strip, so it may be smaller than one
            ImageValidationResult extraValidation = imageValidationService.validate(extra.imageData());
            if (!extraValidation.isValid()) {
                log.error("Refusing to save the strip for {} on {}: image {} of {} is invalid: {}", comic.getName(), date, extraImages.size() + 2,
                        data.extraImages().size() + 1, extraValidation.getErrorMessage());
                return SaveResult.validationFailed(extraValidation.getErrorMessage());
            }
            extraImages.add(new StripImage(extraValidation.getWidth(), extraValidation.getHeight(), extra.altText()));
        }

        // Create directory structure if it doesn't exist
        File file = stripFile(comic, date);
        File directory = file.getParentFile();
        if (!directory.exists() && !directory.mkdirs()) {
            log.error("Failed to create directory: {}", directory.getAbsolutePath());
            return SaveResult.ioError("Failed to create directory: " + directory.getAbsolutePath());
        }

        try {
            // The first image goes last: once it exists, the strip is whole
            ExtraStripImages.write(file.toPath(), data.extraImages());
            NfsFileOperations.atomicWrite(file.toPath(), imageData);
        } catch (IOException e) {
            ExtraStripImages.delete(file.toPath());
            log.error("Failed to write comic strip file {} for {} on {}", file.getAbsolutePath(), comic.getName(), date, e);
            return SaveResult.ioError("File write failed: " + e.getMessage());
        }
        log.info("Saved comic strip to: {}", file.getAbsolutePath());

        // Add to hash cache after successful save (non-critical)
        try {
            duplicateHashCacheService.addImageToCache(comic.getId(), comic.getName(), date, imageData,
                    file.getAbsolutePath());
        } catch (Exception e) {
            log.warn("Failed to update hash cache for {} on {} (non-critical): {}", comic.getName(), date, e.toString());
        }

        // Add to the persistent date index - CRITICAL operation
        log.debug("Calling comicIndexService.addDateToIndex for comic {} (id={}) on date {}",
                 comic.getName(), comic.getId(), date);
        try {
            comicIndexService.addDateToIndex(comic.getId(), comic.getName(), date);
        } catch (Exception e) {
            // Index update is CRITICAL - if it fails, the file becomes an orphan
            // We should delete the file to maintain consistency
            log.error("Index update failed for {} on {}, rolling back file write", comic.getName(), date, e);
            if (!file.delete()) {
                log.error("CRITICAL: Failed to delete orphan file: {}", file.getAbsolutePath());
            }
            ExtraStripImages.delete(file.toPath());
            return SaveResult.ioError("Index update failed: " + e.getMessage());
        }

        // Add to strip number index for indexed comics (non-critical)
        if (data.stripNumber() != null) {
            try {
                stripNumberIndexService.addStripNumberToIndex(comic.getId(), comic.getName(), data.stripNumber());
            } catch (Exception e) {
                log.warn("Failed to update strip number index for {} strip #{} (non-critical): {}", comic.getName(), data.stripNumber(), e.toString());
            }
        }

        // After successfully saving the image, analyze and save metadata (non-critical)
        try {
            ImageMetadata metadata = imageAnalysisService.analyzeImage(comic.getId(), comic.getName(), imageData,
                    file.getAbsolutePath(), validation, null, data.text());
            if (!extraImages.isEmpty()) {
                metadata = metadata.toBuilder().extraImages(extraImages).build();
            }
            boolean saved = imageMetadataRepository.saveMetadata(metadata);
            if (saved) {
                log.debug("Saved metadata for comic strip: {}", file.getAbsolutePath());
            } else {
                log.warn(
                        "Failed to save metadata for comic strip {} on {}: metadata validation failed or incomplete",
                        comic.getName(), date);
            }
        } catch (Exception e) {
            // Log but don't fail the save operation if metadata capture fails (non-critical)
            log.warn("Failed to save metadata for {} on {} (non-critical)", comic.getName(), date, e);
        }

        return SaveResult.saved();
    }

    @Override
    public boolean saveAvatar(@lombok.NonNull ComicIdentifier comic, @lombok.NonNull byte[] imageData) {

        // Validate avatar image
        ImageValidationResult validation = imageValidationService.validate(imageData);
        if (!validation.isValid()) {
            log.error("Refusing to save invalid avatar for {}: {}",
                    comic.getName(), validation.getErrorMessage());
            return false;
        }

        log.debug("Saving validated {} avatar for {}: {}x{}",
                validation.getFormat(), comic.getName(),
                validation.getWidth(), validation.getHeight());

        // Create directory structure if it doesn't exist
        File directory = new File(String.format(COMBINE_PATH, getCacheRoot().toAbsolutePath(),
                comic.getDirectoryName()));
        if (!directory.exists() && !directory.mkdirs()) {
            log.error("Failed to create directory: {}", directory.getAbsolutePath());
            return false;
        }

        // Create the file
        File file = new File(String.format(COMBINE_PATH, directory.getAbsolutePath(), AVATAR_FILE));

        try {
            NfsFileOperations.atomicWrite(file.toPath(), imageData);
            return true;
        } catch (IOException e) {
            log.error("Failed to save avatar for {} to {}", comic.getName(), file.getAbsolutePath(), e);
            return false;
        }
    }

    @Override
    public Optional<ImageDto> getStrip(@lombok.NonNull ComicIdentifier comic, @lombok.NonNull LocalDate date) {

        File file = stripFile(comic, date);
        if (!file.exists()) {
            return Optional.empty();
        }

        long start = System.nanoTime();
        try {
            ImageDto dto = ImageUtils.getImageDto(file);
            imageMetadataRepository.loadMetadata(file.getAbsolutePath())
                    .ifPresent(metadata -> {
                        dto.setTranscript(metadata.getTranscript());
                        dto.setAltText(metadata.getAltText());
                    });
            return Optional.of(dto);
        } catch (IOException e) {
            log.error("Failed to read comic strip {} for {} on {}", file.getAbsolutePath(), comic.getName(), date, e);
            return Optional.empty();
        } finally {
            StorageTimings.record(file.getAbsolutePath(), start);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<ImageDto> getStripImage(@lombok.NonNull ComicIdentifier comic, @lombok.NonNull LocalDate date, int number) {
        File file = ExtraStripImages.file(stripFile(comic, date).toPath(), number).toFile();
        if (!file.exists()) {
            return Optional.empty();
        }
        return read(file, "image " + number + " of the strip for " + comic.getName() + " on " + date);
    }

    @Override
    public Optional<ImageDto> getStripInfo(@lombok.NonNull ComicIdentifier comic, @lombok.NonNull LocalDate date) {
        File file = stripFile(comic, date);

        long start = System.nanoTime();
        try {
            Optional<ImageMetadata> metadata = imageMetadataRepository.loadMetadata(file.getAbsolutePath());
            if (metadata.isPresent() && metadata.get().getWidth() > 0 && metadata.get().getHeight() > 0) {
                return Optional.of(ImageDto.builder()
                        .mimeType("image/png")
                        .width(metadata.get().getWidth())
                        .height(metadata.get().getHeight())
                        .imageDate(date)
                        .transcript(metadata.get().getTranscript())
                        .altText(metadata.get().getAltText())
                        .extraImages(Optional.ofNullable(metadata.get().getExtraImages()).orElse(List.of()))
                        .build());
            }

            // No usable sidecar: read the sizes from the images' headers
            if (!file.exists()) {
                return Optional.empty();
            }
            ImageUtils.Dimensions size = ImageUtils.readDimensions(file);
            return Optional.of(ImageDto.builder()
                    .mimeType("image/png")
                    .width(size.width())
                    .height(size.height())
                    .imageDate(date)
                    .transcript(metadata.map(ImageMetadata::getTranscript).orElse(null))
                    .altText(metadata.map(ImageMetadata::getAltText).orElse(null))
                    .extraImages(ExtraStripImages.measure(file.toPath()))
                    .build());
        } catch (IOException e) {
            log.error("Failed to read comic strip {} for {} on {}", file.getAbsolutePath(), comic.getName(), date, e);
            return Optional.empty();
        } finally {
            StorageTimings.record(file.getAbsolutePath(), start);
        }
    }

    private File stripFile(ComicIdentifier comic, LocalDate date) {
        String yearPath = date.format(DateTimeFormatter.ofPattern("yyyy"));
        String filename = date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        return new File(String.format("%s/%s/%s/%s.png", getCacheRoot().toAbsolutePath(),
                comic.getDirectoryName(), yearPath, filename));
    }

    @Override
    public boolean avatarExists(@lombok.NonNull ComicIdentifier comic) {
        return new File(String.format("%s/%s/%s", getCacheRoot().toAbsolutePath(),
                comic.getDirectoryName(), AVATAR_FILE)).exists();
    }

    @Override
    public Optional<ImageDto> getAvatar(@lombok.NonNull ComicIdentifier comic) {

        File file = new File(String.format("%s/%s/%s", getCacheRoot().toAbsolutePath(),
                comic.getDirectoryName(), AVATAR_FILE));

        if (!file.exists()) {
            log.debug("Avatar not found for {}", comic.getName());
            return Optional.empty();
        }

        return read(file, "the avatar of " + comic.getName());
    }

    private static Optional<ImageDto> read(File file, String what) {
        long start = System.nanoTime();
        try {
            return Optional.of(ImageUtils.getImageDto(file));
        } catch (IOException e) {
            log.error("Failed to read {} from {}", what, file.getAbsolutePath(), e);
            return Optional.empty();
        } finally {
            StorageTimings.record(file.getAbsolutePath(), start);
        }
    }

    @Override
    public Optional<LocalDate> getNextStripDate(@lombok.NonNull ComicIdentifier comic,
                                                     @lombok.NonNull LocalDate fromDate) {
        return comicIndexService.getNextDate(comic.getId(), comic.getName(), fromDate);
    }

    @Override
    public Optional<LocalDate> getPreviousStripDate(@lombok.NonNull ComicIdentifier comic,
                                                         @lombok.NonNull LocalDate fromDate) {
        return comicIndexService.getPreviousDate(comic.getId(), comic.getName(), fromDate);
    }

    @Override
    public Optional<LocalDate> getNewestStripDate(@lombok.NonNull ComicIdentifier comic) {
        return comicIndexService.getNewestDate(comic.getId(), comic.getName());
    }

    @Override
    public Optional<LocalDate> getOldestStripDate(@lombok.NonNull ComicIdentifier comic) {
        return comicIndexService.getOldestDate(comic.getId(), comic.getName());
    }

    @Override
    public List<LocalDate> getAvailableDates(@lombok.NonNull ComicIdentifier comic) {
        return comicIndexService.getAvailableDates(comic.getId(), comic.getName());
    }

    @Override
    public boolean stripExists(@lombok.NonNull ComicIdentifier comic, @lombok.NonNull LocalDate date) {
        return stripFile(comic, date).exists();
    }

    /**
     * {@inheritDoc}
     * <p>
     * The directory is first moved to {@code tmp/} in one step, so the comic is never left with only some of its strips. Files that then can't be deleted
     * (the NAS owns its {@code @eaDir} folders) stay in {@code tmp/}, which nothing reads.
     */
    @Override
    public boolean deleteComic(@lombok.NonNull ComicIdentifier comic) {
        Path directory = getCacheRoot().resolve(comic.getDirectoryName());
        if (Files.isDirectory(directory)) {
            Path trash;
            try {
                Path tmp = Files.createDirectories(getCacheRoot().resolve(CacheLayout.TMP_DIRECTORY));
                trash = Files.move(directory, tmp.resolve(DELETED_COMIC_PREFIX + comic.getId() + "-" + UUID.randomUUID()), StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                log.error("Failed to delete {}: its directory {} could not be moved", comic.getName(), directory, e);
                return false;
            }
            if (!deleteDirectory(trash.toFile())) {
                log.warn("Deleted {}, but some of its files could not be removed from {}; they are safe to delete by hand", comic.getName(), trash);
            }
        }
        // Keyed by id, which a new comic may get again
        comicIndexService.invalidateCache(comic.getId());
        stripNumberIndexService.invalidateCache(comic.getId());
        duplicateHashCacheService.invalidateCache(comic.getId());
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public FolderMoveResult moveComicFolder(@lombok.NonNull ComicIdentifier from, @lombok.NonNull ComicIdentifier to) {
        Path source = getCacheRoot().resolve(from.getDirectoryName());
        Path target = getCacheRoot().resolve(to.getDirectoryName());
        FolderMoveResult result = FolderMoveResult.NO_FOLDER;
        try {
            // Not Files.isDirectory: a folder that can't be looked at must not pass for a missing one
            if (Files.readAttributes(source, BasicFileAttributes.class).isDirectory()) {
                // The same file when only the capitals differ on a file system that ignores them
                if (Files.exists(target) && !Files.isSameFile(source, target)) {
                    return FolderMoveResult.TARGET_TAKEN;
                }
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
                log.info("Moved the folder of renamed comic {} from {} to {}", to.getName(), source, target);
                result = FolderMoveResult.MOVED;
            }
        } catch (NoSuchFileException _) {
            log.debug("No folder {} to move for {}", source, to.getName());
        } catch (IOException e) {
            log.error("Failed to move the folder of {} from {} to {}", from.getName(), source, target, e);
            return FolderMoveResult.FAILED;
        }
        comicIndexService.invalidateCache(from.getId());
        stripNumberIndexService.invalidateCache(from.getId());
        duplicateHashCacheService.invalidateCache(from.getId());
        return result;
    }

    private boolean deleteDirectory(File directory) {
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    deleteDirectory(file);
                } else if (!file.delete()) {
                    log.debug("Could not delete {}", file.getAbsolutePath());
                }
            }
        }
        return directory.delete();
    }

    @Override
    public Path getCacheRoot() {
        return Path.of(cacheProperties.getLocation());
    }
}
