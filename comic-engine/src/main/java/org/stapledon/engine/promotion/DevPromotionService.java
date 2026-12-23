package org.stapledon.engine.promotion;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.PromotionManifest;
import org.stapledon.common.dto.SaveResult;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.service.RetrievalStatusService;
import org.stapledon.common.util.LogContext;
import org.stapledon.engine.batch.BackfillOutcome;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.management.ComicRecordService;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import lombok.extern.slf4j.Slf4j;

/**
 * The receiving side of promotion: copies the strips that another instance (dev, at {@code comics.promotion.source-url}) has and this one is
 * missing, so this instance doesn't download them a second time. Reads that instance's manifest for the last few days, then fetches each strip
 * this instance has no file for and saves it through {@link ComicStorageFacade#saveStrip}, which validates it, skips duplicates
 * and updates the date index, image hashes and metadata sidecar like any download. Never overwrites a strip. Each promoted strip gets a
 * successful retrieval record, replacing any failed attempt this instance recorded for that date.
 * <p>
 * Comics are matched on source and source identifier. Only comics that exist and are enabled here are promoted; indexed sources (such as Freefall)
 * are left to their own download, since their strip numbers aren't part of the manifest. {@link ArchivePromotionService} copies full archives.
 */
@Slf4j
@Service
public class DevPromotionService {

    private final ComicRecordService comicRecords;
    private final ComicStorageFacade storageFacade;
    private final DownloaderFacade downloaderFacade;
    private final RetrievalStatusService retrievalStatusService;
    private final Clock clock;
    private final DevInstance dev;
    private final int maxDays;

    public DevPromotionService(ComicRecordService comicRecords, ComicStorageFacade storageFacade, DownloaderFacade downloaderFacade,
            RetrievalStatusService retrievalStatusService, Clock clock, DevInstance dev, @Value("${comics.promotion.max-days:7}") int maxDays) {
        this.comicRecords = comicRecords;
        this.storageFacade = storageFacade;
        this.downloaderFacade = downloaderFacade;
        this.retrievalStatusService = retrievalStatusService;
        this.clock = clock;
        this.dev = dev;
        this.maxDays = maxDays;
    }

    /**
     * Counts from one promotion run. {@code notHere} is the number of the other instance's comics with no enabled match here.
     */
    public record PromotionResult(boolean configured, int comics, int promoted, int alreadyHere, int duplicates, int failed, int notHere) {

        static PromotionResult notConfigured() {
            return new PromotionResult(false, 0, 0, 0, 0, 0, 0);
        }
    }

    /**
     * Promotes the strips of the last {@code days} days (1 = today only), optionally only one source ({@code null}, blank or "ALL" for all)
     * or one comic (this instance's id). Returns without doing anything when promotion isn't configured. Throws IllegalArgumentException when
     * {@code days} is outside 1..{@code comics.promotion.max-days}, and {@link DevInstance.PromotionException} when the other instance can't be read.
     */
    public PromotionResult promote(int days, String sourceFilter, Integer comicId) {
        if (days < 1 || days > maxDays) {
            throw new IllegalArgumentException("days must be between 1 and " + maxDays + ", not " + days);
        }
        if (!dev.isConfigured()) {
            log.info("Promotion isn't configured (comics.promotion.source-url and comics.promotion.token); nothing to do");
            return PromotionResult.notConfigured();
        }
        long start = System.currentTimeMillis();
        LocalDate to = LocalDate.now(clock);
        LocalDate from = to.minusDays(days - 1L);
        boolean allSources = isEverySource(sourceFilter);

        Map<String, Comic> candidates = new HashMap<>();
        for (Comic comic : comicRecords.getAllComics()) {
            if (comic.isEnabled() && matches(comic, sourceFilter, comicId) && !downloaderFacade.isIndexedSource(comic.getSource())) {
                candidates.put(key(comic.getSource(), comic.getSourceIdentifier()), comic);
            }
        }
        if (candidates.isEmpty()) {
            log.info("No enabled comics here match (source={}, comic={}); nothing to promote", allSources ? "ALL" : sourceFilter, comicId);
            return new PromotionResult(true, 0, 0, 0, 0, 0, 0);
        }

        // One comic: ask only for it. One source: only that source
        Comic only = candidates.size() == 1 ? candidates.values().iterator().next() : null;
        String manifestSource = only != null ? only.getSource() : allSources ? null : sourceFilter;
        String manifestIdentifier = only != null ? only.getSourceIdentifier() : null;
        PromotionManifest manifest = dev.manifest(from, to, manifestSource, manifestIdentifier);

        int comics = 0;
        int promoted = 0;
        int alreadyHere = 0;
        int duplicates = 0;
        int failed = 0;
        int notHere = 0;
        for (PromotionManifest.ComicManifest theirs : manifest.comics() == null ? List.<PromotionManifest.ComicManifest>of() : manifest.comics()) {
            Comic comic = candidates.get(key(theirs.source(), theirs.sourceIdentifier()));
            if (comic == null) {
                log.debug("{} ({}/{}) has no enabled match here; skipped", theirs.name(), theirs.source(), theirs.sourceIdentifier());
                notHere++;
                continue;
            }
            comics++;
            LocalDate oldestSaved = null;
            LocalDate newestSaved = null;
            try (var _ = MDC.putCloseable(LogContext.COMIC, comic.getName())) {
                for (LocalDate date : theirs.dates() == null ? List.<LocalDate>of() : theirs.dates()) {
                    if (date.isBefore(from) || date.isAfter(to)) {
                        continue;
                    }
                    try (var _ = MDC.putCloseable(LogContext.DATE, date.toString())) {
                        // As it is now: it may have been renamed since the run began
                        ComicIdentifier id = ComicIdentifier.from(comicRecords.getComic(comic.getId()).orElse(comic));
                        if (storageFacade.stripExists(id, date)) {
                            log.debug("{} {} is already here", comic.getName(), date);
                            alreadyHere++;
                            continue;
                        }
                        Optional<BackfillOutcome> outcome = copyStrip(comic, date);
                        if (outcome.isEmpty()) {
                            break;
                        }
                        if (outcome.get() == BackfillOutcome.SAVED) {
                            promoted++;
                            oldestSaved = oldestSaved == null || date.isBefore(oldestSaved) ? date : oldestSaved;
                            newestSaved = newestSaved == null || date.isAfter(newestSaved) ? date : newestSaved;
                        } else if (outcome.get() == BackfillOutcome.DUPLICATE) {
                            duplicates++;
                        } else {
                            failed++;
                        }
                    }
                }
            }
            if (newestSaved != null) {
                updateDateRange(comic.getId(), oldestSaved, newestSaved);
            }
        }

        log.info("Promoted {} strips from {} for {} to {} (comics={} already-here={} duplicate={} failed={} not-here={}) in {}ms",
                promoted, dev.url(), from, to, comics, alreadyHere, duplicates, failed, notHere, System.currentTimeMillis() - start);
        return new PromotionResult(true, comics, promoted, alreadyHere, duplicates, failed, notHere);
    }

    /**
     * Copies one strip, with all its images, and records it as retrieved. A strip that can't be fetched is logged (one WARN). Empty when the comic was
     * deleted meanwhile.
     */
    Optional<BackfillOutcome> copyStrip(Comic comic, LocalDate date) {
        long start = System.currentTimeMillis();
        Optional<ComicSaveData> strip;
        try {
            strip = dev.strip(comic, date);
        } catch (IOException e) {
            log.warn("Couldn't promote {} {}: {}", comic.getName(), date, e.toString());
            return Optional.of(BackfillOutcome.ERROR);
        }
        if (strip.isEmpty()) {
            log.warn("Couldn't promote {} {}: {} doesn't have it", comic.getName(), date, dev.url());
            return Optional.of(BackfillOutcome.UNAVAILABLE);
        }
        Optional<SaveResult> written = comicRecords.writeToFolder(comic.getId(),
                current -> storageFacade.saveStrip(ComicIdentifier.from(current), date, strip.get()));
        if (written.isEmpty()) {
            log.info("{} was deleted during the promotion; skipping the rest of its strips", comic.getName());
            return Optional.empty();
        }
        SaveResult result = written.get();
        if (result.wasSaved()) {
            log.debug("Promoted {} {}", comic.getName(), date);
            // Replaces a failed download's record, so retrieval status matches what's on disk
            retrievalStatusService.recordRetrievalResult(ComicRetrievalRecord.success(comic.getId(), comic.getName(), date,
                    comic.getSource(), System.currentTimeMillis() - start, (long) strip.get().imageData().length));
            return Optional.of(BackfillOutcome.SAVED);
        }
        if (result.getOutcome() == SaveResult.Outcome.DUPLICATE_SKIPPED) {
            return Optional.of(BackfillOutcome.DUPLICATE);
        }
        // The storage facade logged the cause
        log.debug("Couldn't save promoted strip {} {}: {}", comic.getName(), date, result.getMessage());
        return Optional.of(BackfillOutcome.NOT_SAVED);
    }

    /**
     * Widens the comic's oldest and newest dates to cover the promoted strips.
     */
    void updateDateRange(int comicId, LocalDate oldestSaved, LocalDate newestSaved) {
        comicRecords.updateComic(comicId, current -> {
            LocalDate oldest = current.getOldest() == null || oldestSaved.isBefore(current.getOldest()) ? oldestSaved : current.getOldest();
            LocalDate newest = current.getNewest() == null || newestSaved.isAfter(current.getNewest()) ? newestSaved : current.getNewest();
            boolean unchanged = oldest.equals(current.getOldest()) && newest.equals(current.getNewest());
            return unchanged ? current : current.toBuilder().oldest(oldest).newest(newest).build();
        });
    }

    /**
     * Whether a comic can be matched on the other instance and passes a job's filters.
     */
    static boolean matches(Comic comic, String sourceFilter, Integer comicId) {
        return comic.getSource() != null && comic.getSourceIdentifier() != null
                && (isEverySource(sourceFilter) || sourceFilter.equals(comic.getSource()))
                && (comicId == null || comicId == comic.getId());
    }

    /**
     * What identifies a comic on both instances.
     */
    static String key(String source, String sourceIdentifier) {
        return source + "/" + sourceIdentifier;
    }

    private static boolean isEverySource(String sourceFilter) {
        return sourceFilter == null || sourceFilter.isBlank() || "ALL".equalsIgnoreCase(sourceFilter);
    }
}
