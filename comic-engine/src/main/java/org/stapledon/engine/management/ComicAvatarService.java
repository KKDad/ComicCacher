package org.stapledon.engine.management;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.engine.downloader.DownloaderFacade;

/**
 * Comic avatars: reads, downloads and saves them, and keeps each comic's {@code avatarAvailable} flag true to what is on disk.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ComicAvatarService {

    private final ComicRecordService comics;
    private final ComicStorageFacade storageFacade;
    private final DownloaderFacade downloaderFacade;

    /**
     * Gets the avatar image for the specified comic.
     */
    public Optional<ImageDto> getAvatar(int comicId) {
        return comics.getComic(comicId).flatMap(comic -> storageFacade.getAvatar(ComicIdentifier.from(comic)));
    }

    /**
     * Downloads missing avatars for all comics that have a source configured
     * but no avatar on disk. Updates the avatarAvailable flag accordingly.
     */
    public int downloadMissingAvatars() {
        int downloaded = 0;
        int skipped = 0;
        int failed = 0;

        for (Comic comic : comics.getAllComics()) {
            // Skip if avatar already exists on disk
            if (storageFacade.getAvatar(ComicIdentifier.from(comic)).isPresent()) {
                skipped++;
                continue;
            }

            // Skip if no source configured
            if (comic.getSource() == null || comic.getSource().isEmpty()) {
                log.debug("Skipping avatar download for '{}' - no source configured", comic.getName());
                continue;
            }

            if (fetchAvatar(comic.getId())) {
                downloaded++;
            } else {
                failed++;
            }
        }

        log.info("Avatar backfill complete: {} downloaded, {} skipped (already exist), {} failed",
                downloaded, skipped, failed);
        return downloaded;
    }

    /**
     * Downloads one comic's avatar from its source (throttled like any source request) and saves it.
     */
    public boolean fetchAvatar(int comicId) {
        Optional<Comic> found = comics.getComic(comicId);
        if (found.isEmpty()) {
            log.warn("Comic with ID {} not found, cannot fetch its avatar", comicId);
            return false;
        }
        Comic comic = found.get();
        if (comic.getSource() == null || comic.getSource().isEmpty()) {
            log.debug("Skipping avatar download for '{}' - no source configured", comic.getName());
            return false;
        }

        log.info("Downloading avatar for '{}'", comic.getName());
        Optional<byte[]> avatarData = downloaderFacade.downloadAvatar(comic.getId(), comic.getName(), comic.getSource(), comic.getSourceIdentifier());
        if (avatarData.isPresent()) {
            return saveAvatar(comicId, avatarData.get());
        }

        // Download failed: make sure the flag reflects reality
        comics.updateComic(comicId, current -> current.isAvatarAvailable() && !storageFacade.avatarExists(ComicIdentifier.from(current))
                ? current.toBuilder().avatarAvailable(false).build()
                : current);
        log.warn("Could not download avatar for '{}'", comic.getName());
        return false;
    }

    /**
     * Saves already-downloaded, validated image bytes as a comic's avatar and marks it available.
     */
    public boolean saveAvatar(int comicId, byte[] imageData) {
        Optional<Comic> found = comics.getComic(comicId);
        if (found.isEmpty()) {
            return false;
        }
        Comic comic = found.get();
        boolean saved = comics.writeToFolder(comicId, current -> storageFacade.saveAvatar(ComicIdentifier.from(current), imageData)).orElse(false);
        if (!saved) {
            log.error("Failed to save avatar for '{}'", comic.getName());
            return false;
        }
        comics.updateComic(comicId, current -> current.isAvatarAvailable() ? current : current.toBuilder().avatarAvailable(true).build());
        log.info("Saved avatar for '{}'", comic.getName());
        return true;
    }
}
