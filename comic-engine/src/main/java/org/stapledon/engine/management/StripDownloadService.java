package org.stapledon.engine.management;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicConfig;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.SaveResult;
import org.stapledon.common.dto.StartSource;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.service.RetrievalStatusService;
import org.stapledon.common.util.LogContext;
import org.stapledon.engine.downloader.DownloaderConstants;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.storage.StripNumberIndexService;

/**
 * Downloads strips and saves them: the daily run over every comic, and single strips for the backfill and for retries. Every path ends in
 * {@link #saveDownloadedStrip}, which records the strip on the comic as it is then, not as it was when the download started.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripDownloadService {

    private final ComicRecordService comics;
    private final ComicStorageFacade storageFacade;
    private final ComicConfigurationService configFacade;
    private final DownloaderFacade downloaderFacade;
    private final RetrievalStatusService retrievalStatusService;
    private final StripNumberIndexService stripNumbers;
    @Qualifier("sourceDownloadExecutor")
    private final Executor sourceDownloadExecutor;
    private final Clock clock;

    /**
     * Updates comics by downloading strips for the specified date, filtered by source.
     * When sourceFilter is null or "ALL", downloads from all sources.
     */
    public List<ComicDownloadResult> downloadStripsForDate(LocalDate date, String sourceFilter) {
        boolean hasSourceFilter = sourceFilter != null && !"ALL".equalsIgnoreCase(sourceFilter);

        try {
            // Log if attempting to download future dates
            LocalDate today = LocalDate.now(clock);
            if (date.isAfter(today)) {
                log.warn("Future date: attempting to download comics for {} which is AFTER today ({})",
                        date, today);
            } else {
                log.info("Downloading comics for date: {} (today: {}, sourceFilter: {})", date, today, sourceFilter);
            }

            // Get the current comic configuration
            ComicConfig config = configFacade.loadComicConfig();

            if (config == null || config.getComics() == null) {
                log.warn("Comic configuration is null or empty");
                return new ArrayList<>();
            }

            DayOfWeek dayOfWeek = date.getDayOfWeek();

            // Apply all eligibility filters and group remaining comics by source. LinkedHashMap to keep grouping deterministic for tests.
            Map<String, List<Comic>> bySource = new LinkedHashMap<>();
            for (Comic comic : config.getComics()) {
                if (!isEligibleForDownload(comic, date, dayOfWeek, sourceFilter, hasSourceFilter)) {
                    continue;
                }
                bySource.computeIfAbsent(comic.getSource(), s -> new ArrayList<>()).add(comic);
            }

            if (bySource.isEmpty()) {
                log.info("No comics eligible for download on {} (sourceFilter: {})", date, sourceFilter);
                return new ArrayList<>();
            }

            // Run one task per source in parallel; each task processes its source serially, paced by SourceThrottleService inside the strategy.
            log.info("Dispatching {} source download tasks: {}", bySource.size(), bySource.keySet());
            List<CompletableFuture<List<ComicDownloadResult>>> futures = bySource.entrySet().stream()
                    .map(entry -> CompletableFuture.supplyAsync(() -> downloadAllForSource(entry.getKey(), entry.getValue(), date), sourceDownloadExecutor))
                    .toList();

            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

            return futures.stream()
                    .flatMap(f -> f.join().stream())
                    .collect(Collectors.toCollection(ArrayList::new));
        } catch (Exception e) {
            // Let the caller fail (the batch step, so the job ends FAILED instead of COMPLETED with nothing downloaded)
            throw new IllegalStateException("Comic download run for " + date + " failed: " + e.getMessage(), e);
        }
    }

    /**
     * Downloads and saves a specific comic strip for the specified date. The result's {@code saveOutcome} says whether the image was saved or skipped as a
     * duplicate of another date. With {@code failFastOnRateLimit}, an HTTP 429 fails at once (the source still backs off) instead of being retried. Returns
     * empty if the strip was already cached, the comic has no source, or the save failed.
     */
    public Optional<ComicDownloadResult> downloadStripForDate(Comic comic, LocalDate date, boolean failFastOnRateLimit) {
        // Validate comic has a source
        if (comic.getSource() == null || comic.getSource().isEmpty()) {
            log.warn("Cannot download comic '{}' - has null or empty source", comic.getName());
            return Optional.empty();
        }

        // Check if comic already exists on disk
        if (storageFacade.stripExists(currentFolder(comic), date)) {
            log.debug("Comic '{}' for {} already cached", comic.getName(), date);
            return Optional.empty();
        }

        // Create download request and download
        ComicDownloadRequest request = ComicDownloadRequest.builder().comicId(comic.getId()).comicName(comic.getName())
                .source(comic.getSource())
                .sourceIdentifier(comic.getSourceIdentifier()).date(date).failFastOnRateLimit(failFastOnRateLimit).build();

        ComicDownloadResult result = downloaderFacade.downloadStrip(request);

        if (result.isSuccessful()) {
            LocalDate saveDate = result.getActualDate() != null ? result.getActualDate() : date;
            return saveDownloadedStrip(comic, saveDate, result).map(outcome -> result.toBuilder().saveOutcome(outcome).build());
        }

        return Optional.of(result);
    }

    /**
     * Downloads and saves the latest strip for an indexed comic.
     * This is used by the daily download job for indexed comics. Returns empty if that date is already stored or the save failed.
     */
    public Optional<ComicDownloadResult> downloadLatestStrip(Comic comic) {
        if (comic.getSource() == null || comic.getSource().isEmpty()) {
            log.warn("Cannot download comic '{}' - has null or empty source", comic.getName());
            return Optional.empty();
        }

        if (downloaderFacade.latestStripNumber(comic.getSource()).filter(number -> isStored(comic, number)).isPresent()) {
            log.debug("The latest strip of '{}' is already cached", comic.getName());
            return Optional.empty();
        }

        ComicDownloadResult result = downloaderFacade.downloadLatestStrip(comic);

        if (result.isSuccessful()) {
            if (result.getActualDate() == null) {
                return Optional.of(withoutDate(comic, result));
            }

            Optional<LocalDate> freeDate = freeDate(comic, result);
            if (freeDate.isEmpty()) {
                log.debug("Comic '{}' for {} already cached", comic.getName(), result.getActualDate());
                return Optional.empty();
            }

            return saveDownloadedStrip(comic, freeDate.get(), result).map(outcome -> result.toBuilder().saveOutcome(outcome).build());
        }

        return Optional.of(result);
    }

    /**
     * Downloads and saves a specific strip by number for an indexed comic.
     * This is used by the backfill job for indexed comics.
     */
    public Optional<ComicDownloadResult> downloadStripByNumber(Comic comic, int stripNumber) {
        if (comic.getSource() == null || comic.getSource().isEmpty()) {
            log.warn("Cannot download comic '{}' - has null or empty source", comic.getName());
            return Optional.empty();
        }

        ComicDownloadResult result = downloaderFacade.downloadStrip(comic, stripNumber);

        if (result.isSuccessful()) {
            if (result.getActualDate() == null) {
                return Optional.of(withoutDate(comic, result));
            }

            // Another strip already has this date, so this number can't be stored. Say so, or the backfill would ask for it forever
            Optional<LocalDate> freeDate = freeDate(comic, result);
            if (freeDate.isEmpty()) {
                log.debug("Comic '{}' for {} already cached", comic.getName(), result.getActualDate());
                return Optional.of(result.toBuilder().saveOutcome(SaveResult.Outcome.DUPLICATE_SKIPPED).build());
            }

            return saveDownloadedStrip(comic, freeDate.get(), result).map(outcome -> result.toBuilder().saveOutcome(outcome).build());
        }

        return Optional.of(result);
    }

    /**
     * A numbered strip whose date isn't known fails: filed under today, an old strip would pass for today's.
     */
    private static ComicDownloadResult withoutDate(Comic comic, ComicDownloadResult strip) {
        String problem = String.format("Strip #%d for %s has no date, so it can't be filed", strip.getStripNumber(), comic.getName());
        log.warn(problem);
        return ComicDownloadResult.failure(strip.getRequest(), problem);
    }

    /**
     * The date to store a numbered strip under: its own, or when that is taken and the source allows it, the nearest earlier free day. Empty when the
     * strip can't be stored or already is.
     */
    private Optional<LocalDate> freeDate(Comic comic, ComicDownloadResult strip) {
        ComicIdentifier folder = currentFolder(comic);
        LocalDate date = strip.getActualDate();
        if (!downloaderFacade.movesTakenDates(comic.getSource())) {
            return storageFacade.stripExists(folder, date) ? Optional.empty() : Optional.of(date);
        }
        // Whatever its date: the source may have given it another one since it was stored
        if (isStored(comic, strip.getStripNumber())) {
            return Optional.empty();
        }
        LocalDate free = date;
        while (storageFacade.stripExists(folder, free)) {
            if (holdsImage(folder, free, strip.getImageData())) {
                return Optional.empty();
            }
            free = free.minusDays(1);
        }
        if (!free.equals(date)) {
            log.info("Strip #{} of '{}' goes to {}: {} is taken", strip.getStripNumber(), comic.getName(), free, date);
        }
        return Optional.of(free);
    }

    /**
     * Whether this very image is stored under the date: a strip can be on disk without its number, for example while its archive is copied from dev.
     */
    private boolean holdsImage(ComicIdentifier folder, LocalDate date, byte[] image) {
        return storageFacade.getStrip(folder, date)
                .filter(stored -> Arrays.equals(Base64.getDecoder().decode(stored.getImageData()), image))
                .isPresent();
    }

    private boolean isStored(Comic comic, int stripNumber) {
        ComicIdentifier folder = currentFolder(comic);
        return stripNumbers.getDownloadedStripNumbers(folder.getId(), folder.getName()).contains(stripNumber);
    }

    // The one a long run holds may have been renamed since it started
    private ComicIdentifier currentFolder(Comic comic) {
        return ComicIdentifier.from(comics.getComic(comic.getId()).orElse(comic));
    }

    private boolean isEligibleForDownload(Comic comic, LocalDate date, DayOfWeek dayOfWeek, String sourceFilter, boolean hasSourceFilter) {
        if (comic.getSource() == null || comic.getSource().isEmpty()) {
            log.warn("Skipping comic '{}' - has null or empty source", comic.getName());
            return false;
        }
        if (hasSourceFilter && !sourceFilter.equalsIgnoreCase(comic.getSource())) {
            return false;
        }
        if (!comic.isActive()) {
            log.info("Skipping comic '{}' - comic is inactive/discontinued", comic.getName());
            return false;
        }
        if (comic.getPublicationDays() != null && !comic.getPublicationDays().isEmpty()
                && !comic.getPublicationDays().contains(dayOfWeek)) {
            log.info("Skipping comic '{}' - not published on {} (publishes: {})", comic.getName(), dayOfWeek, comic.getPublicationDays());
            return false;
        }
        int releaseDelay = downloaderFacade.releaseDelayDays(comic.getSource());
        if (releaseDelay > 0 && date.isAfter(LocalDate.now(clock).minusDays(releaseDelay))) {
            log.info("Skipping comic '{}' for {} - its source may hold strips back for {} days; the backfill fetches them once free",
                    comic.getName(), date, releaseDelay);
            return false;
        }
        if (storageFacade.stripExists(ComicIdentifier.from(comic), date)) {
            log.info("Skipping comic '{}' for {} - already cached", comic.getName(), date);
            return false;
        }
        return true;
    }

    private List<ComicDownloadResult> downloadAllForSource(String source, List<Comic> sourceComics, LocalDate date) {
        List<ComicDownloadResult> sourceResults = new ArrayList<>(sourceComics.size());
        log.info("Source thread starting: {} ({} comics for {})", source, sourceComics.size(), date);
        long start = System.currentTimeMillis();
        int blockedInARow = 0;
        int skipped = 0;
        try {
            boolean indexed = downloaderFacade.isIndexedSource(source);
            for (Comic comic : sourceComics) {
                if (blockedInARow >= DownloaderConstants.BLOCKED_IN_A_ROW_TO_STOP_SOURCE) {
                    if (skipped++ == 0) {
                        log.warn("Source {} refused {} downloads in a row (HTTP 403); skipping its remaining comics for {}", source, blockedInARow, date);
                    }
                    continue;
                }
                try (var _ = MDC.putCloseable(LogContext.COMIC, comic.getName());
                        var _ = MDC.putCloseable(LogContext.DATE, date.toString())) {
                    if (indexed) {
                        Optional<ComicDownloadResult> indexedResult = downloadLatestStrip(comic);
                        indexedResult.ifPresent(sourceResults::add);
                        blockedInARow = indexedResult.filter(ComicDownloadResult::isBlocked).isPresent() ? blockedInARow + 1 : 0;
                        continue;
                    }

                    ComicDownloadRequest request = ComicDownloadRequest.builder().comicId(comic.getId())
                            .comicName(comic.getName()).source(comic.getSource())
                            .sourceIdentifier(comic.getSourceIdentifier()).date(date).build();

                    ComicDownloadResult result = downloaderFacade.downloadStrip(request);
                    sourceResults.add(result);
                    blockedInARow = result.isBlocked() ? blockedInARow + 1 : 0;

                    if (result.isSuccessful()) {
                        saveDownloadedStrip(comic, date, result);
                    } else {
                        // The strategy already logged the cause at the right level
                        log.debug("Failed to download comic {}: {}", comic.getName(), result.getErrorMessage());
                    }
                } catch (Exception e) {
                    log.error("Error processing comic {} on {}", comic.getName(), date, e);
                }
            }
        } finally {
            log.info("Source thread finished: {} ({} results, {} skipped as blocked, in {}ms)", source, sourceResults.size(), skipped,
                    System.currentTimeMillis() - start);
        }
        return sourceResults;
    }

    /**
     * Saves a downloaded strip and, when it was written, records it on the comic. Every download path ends here. Returns SAVED or DUPLICATE_SKIPPED, or
     * empty when nothing could be saved. The downloader has already recorded the retrieval as SUCCESS, so a failed save replaces that record with
     * STORAGE_ERROR.
     */
    private Optional<SaveResult.Outcome> saveDownloadedStrip(Comic comic, LocalDate date, ComicDownloadResult result) {
        ComicSaveData saveData = ComicSaveData.builder()
                .imageData(result.getImageData())
                .text(result.getText())
                .stripNumber(result.getStripNumber())
                .extraImages(result.getExtraImages())
                .build();

        // Waits out a rename, and then saves under the new name
        Optional<SaveResult> written = comics.writeToFolder(comic.getId(), current -> storageFacade.saveStrip(ComicIdentifier.from(current), date, saveData));
        if (written.isEmpty()) {
            // Saving would bring back the directory of a deleted comic, and fill the caches of an id that may be used again
            log.info("Comic '{}' was deleted while its strip for {} downloaded; not saving it", comic.getName(), date);
            return Optional.empty();
        }
        SaveResult saveResult = written.get();
        if (saveResult.wasSaved()) {
            recordSavedStrip(comic.getId(), date, result.getStripNumber());
        }
        if (saveResult.isSuccess()) {
            return Optional.of(saveResult.getOutcome());
        }

        log.error("Failed to save comic {} for {} to storage: {}", comic.getName(), date, saveResult.getMessage());
        ComicDownloadRequest failed = ComicDownloadRequest.builder().comicId(comic.getId()).comicName(comic.getName()).source(comic.getSource())
                .date(date).stripNumber(result.getRequest().getStripNumber()).build();
        retrievalStatusService.recordRetrievalResult(
                ComicRetrievalRecord.failure(failed, ComicRetrievalStatus.STORAGE_ERROR, "Save failed: " + saveResult.getMessage(), 0, null));
        return Optional.empty();
    }

    /**
     * Widens the comic's stored date range and strip numbers to cover a newly saved strip, writing once and only if something changed. Works on the
     * current comic: the one the download started with may be minutes old, and an admin may have edited it since.
     */
    private void recordSavedStrip(int comicId, LocalDate date, Integer stripNumber) {
        comics.updateComic(comicId, current -> {
            Comic updated = correctFirstStripNumber(current, stripNumber);
            if (updated.getOldest() == null || date.isBefore(updated.getOldest())) {
                updated = updated.toBuilder().oldest(date).build();
            }
            if (updated.getNewest() == null || date.isAfter(updated.getNewest())) {
                updated = updated.toBuilder().newest(date).build();
            }
            if (stripNumber != null && (updated.getLastStripNumber() == null || stripNumber > updated.getLastStripNumber())) {
                updated = updated.toBuilder().lastStripNumber(stripNumber).build();
            }
            return updated;
        });
    }

    /**
     * Lowers {@code firstStripNumber} when a strip with a lower number has been stored, which proves the recorded first strip wrong.
     */
    private static Comic correctFirstStripNumber(Comic comic, Integer storedStripNumber) {
        Integer first = comic.getFirstStripNumber();
        if (storedStripNumber == null || first == null || storedStripNumber >= first) {
            return comic;
        }
        log.warn("First strip number for {} corrected from #{} to #{} (strip on disk)", comic.getName(), first, storedStripNumber);
        log.info("AUDIT comic first strip corrected: id={}, name={}, from={}, to={}, reason=strip on disk", comic.getId(), comic.getName(), first, storedStripNumber);
        return comic.toBuilder()
                .firstStripNumber(storedStripNumber)
                .startSource(comic.getStartSource() != null ? comic.getStartSource() : StartSource.DETECTED)
                .build();
    }
}
