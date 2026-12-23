package org.stapledon.engine.promotion;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.PromotionArchives;
import org.stapledon.common.dto.PromotionArchives.ArchiveManifest;
import org.stapledon.common.dto.StartSource;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.util.LogContext;
import org.stapledon.engine.batch.BackfillOutcome;
import org.stapledon.engine.batch.BackfillStateService;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.source.ComicSource;
import org.stapledon.engine.source.SourceRegistry;
import org.stapledon.engine.storage.StripNumberIndexService;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import lombok.extern.slf4j.Slf4j;

/**
 * Copies the full archives that the other instance (dev) has completed, so this one never fetches an archive from its source. Which comics get one is
 * chosen there: this instance's {@code fullArchive} setting follows its list.
 * <p>
 * Strips are copied by date, for numbered comics too. A numbered comic's strip numbers are added once every strip is here, since stored strips don't
 * know their own number. The archive is then recorded as complete here as well.
 */
@Slf4j
@Service
public class ArchivePromotionService {

    /** Strips in a row the other instance may fail to serve before the run stops: it has probably gone down. */
    private static final int MAX_ERRORS_IN_A_ROW = 3;

    private final BackfillStateService backfillState;
    private final ComicRecordService comicRecords;
    private final ComicStorageFacade storageFacade;
    private final DevInstance dev;
    private final DevPromotionService promotion;
    private final SourceRegistry sources;
    private final StripNumberIndexService stripNumbers;
    private final int maxPerRun;

    /**
     * Copies at most {@code maxPerRun} strips a run.
     */
    public ArchivePromotionService(BackfillStateService backfillState, ComicRecordService comicRecords, ComicStorageFacade storageFacade, DevInstance dev,
            DevPromotionService promotion, SourceRegistry sources, StripNumberIndexService stripNumbers,
            @Value("${batch.promote-from-dev.archive-max-per-run:5000}") int maxPerRun) {
        this.backfillState = backfillState;
        this.comicRecords = comicRecords;
        this.storageFacade = storageFacade;
        this.dev = dev;
        this.promotion = promotion;
        this.sources = sources;
        this.stripNumbers = stripNumbers;
        this.maxPerRun = maxPerRun;
    }

    /**
     * How a run went. Duplicates count as neither.
     */
    public record ArchivePromotionResult(int copied, int failed) {
    }

    /**
     * Copies what is missing here from the other instance's complete archives, newest strips first, optionally only one source's ({@code null}, blank or
     * "ALL" for all) or one comic's. The next run continues where this one stopped. Throws {@link DevInstance.PromotionException} when the other
     * instance can't be read.
     */
    public ArchivePromotionResult promote(String sourceFilter, Integer comicId) {
        List<Comic> comics = comicRecords.getAllComics().stream()
                .filter(comic -> DevPromotionService.matches(comic, sourceFilter, comicId))
                .filter(comic -> sources.find(comic.getSource()).filter(ComicSource::archiveAvailable).isPresent())
                .toList();
        if (!dev.isConfigured() || comics.isEmpty()) {
            return new ArchivePromotionResult(0, 0);
        }
        Optional<PromotionArchives> listed = dev.archives();
        if (listed.isEmpty()) {
            log.warn("{} doesn't serve full archives yet, so none are copied; it needs this version too", dev.url());
            return new ArchivePromotionResult(0, 0);
        }
        Map<String, ArchiveManifest> archives = listed.get().archives().stream()
                .collect(Collectors.toMap(archive -> DevPromotionService.key(archive.source(), archive.sourceIdentifier()), Function.identity(), (first, _) -> first));
        Run run = new Run();
        try {
            for (Comic comic : comics) {
                Optional<ArchiveManifest> archive = Optional.ofNullable(archives.get(DevPromotionService.key(comic.getSource(), comic.getSourceIdentifier())));
                followSwitch(comic, archive.isPresent());
                if (comic.isEnabled() && archive.isPresent() && archive.get().complete()) {
                    try (var _ = MDC.putCloseable(LogContext.COMIC, comic.getName())) {
                        run.copy(comic, archive.get());
                    }
                }
            }
        } finally {
            backfillState.flush();
        }
        log.info("Copied {} archive strips from {} ({} failed)", run.copied, dev.url(), run.failed);
        return new ArchivePromotionResult(run.copied, run.failed);
    }

    /**
     * Wants a full archive here exactly when the other instance does. A comic it doesn't have a full archive of is backfilled here as usual.
     */
    private void followSwitch(Comic comic, boolean wanted) {
        if (!Objects.equals(comic.getFullArchive(), wanted)) {
            log.info("Full archive of {} switched {}, as on {}", comic.getName(), wanted ? "on" : "off", dev.url());
            comicRecords.updateComic(comic.getId(), current -> current.toBuilder().fullArchive(wanted).build());
        }
    }

    /**
     * The strips copied so far, over all comics.
     */
    private final class Run {
        private int attempted;
        private int copied;
        private int errorsInARow;
        private int failed;

        private boolean isOver() {
            return attempted >= maxPerRun || errorsInARow >= MAX_ERRORS_IN_A_ROW;
        }

        private void copy(Comic comic, ArchiveManifest archive) {
            Set<LocalDate> here = new HashSet<>(storageFacade.getAvailableDates(ComicIdentifier.from(comic)));
            List<LocalDate> missing = archive.dates().stream()
                    .filter(date -> !here.contains(date) && !backfillState.isArchiveGivenUp(new DateBackfillTask(comic, date)))
                    .sorted(Comparator.reverseOrder())
                    .toList();
            List<LocalDate> saved = new ArrayList<>();
            boolean allSettled = true;
            for (LocalDate date : missing) {
                Optional<BackfillOutcome> outcome = isOver() ? Optional.empty() : copy(comic, date);
                if (outcome.isEmpty()) {
                    allSettled = false;
                    break;
                }
                if (outcome.get() == BackfillOutcome.SAVED) {
                    saved.add(date);
                }
                allSettled &= outcome.get() == BackfillOutcome.SAVED || outcome.get() == BackfillOutcome.DUPLICATE;
            }
            if (!saved.isEmpty()) {
                promotion.updateDateRange(comic.getId(), saved.getLast(), saved.getFirst());
            }
            if (allSettled) {
                complete(comic, archive);
            }
        }

        /**
         * Copies one strip and remembers how it went; empty when the comic was deleted.
         */
        private Optional<BackfillOutcome> copy(Comic comic, LocalDate date) {
            attempted++;
            Optional<BackfillOutcome> outcome = promotion.copyStrip(comic, date);
            outcome.ifPresent(result -> {
                errorsInARow = result == BackfillOutcome.ERROR ? errorsInARow + 1 : 0;
                if (result == BackfillOutcome.SAVED) {
                    copied++;
                    backfillState.recordSuccess(comic, date);
                    return;
                }
                if (result != BackfillOutcome.DUPLICATE) {
                    failed++;
                }
                // An error is about the other instance, not the strip
                if (result != BackfillOutcome.ERROR) {
                    backfillState.recordArchiveFailure(new DateBackfillTask(comic, date), result);
                }
            });
            return outcome;
        }
    }

    private void complete(Comic comic, ArchiveManifest archive) {
        if (!archive.stripNumbers().isEmpty()) {
            comicRecords.writeToFolder(comic.getId(), current -> {
                stripNumbers.addStripNumbersToIndex(current.getId(), current.getName(), archive.stripNumbers());
                return current;
            });
        }
        comicRecords.updateComic(comic.getId(), current -> archive.stripNumbers().isEmpty() ? withStartDate(current, archive) : withStripNumbers(current, archive))
                .ifPresent(updated -> backfillState.recordArchiveComplete(updated,
                        archive.stripNumbers().isEmpty() ? updated.getSourceStartDate().toString() : updated.getFirstStripNumber().toString(), archive.through()));
    }

    /**
     * Moves the comic's start back to where the archive starts, if it starts later or isn't known.
     */
    private static Comic withStartDate(Comic comic, ArchiveManifest archive) {
        LocalDate start = LocalDate.parse(archive.start());
        return comic.getSourceStartDate() != null && !comic.getSourceStartDate().isAfter(start)
                ? comic
                : comic.toBuilder().sourceStartDate(start).startSource(StartSource.DETECTED).build();
    }

    /**
     * The same for a numbered comic, and raises its newest number to the archive's.
     */
    private static Comic withStripNumbers(Comic comic, ArchiveManifest archive) {
        int first = Integer.parseInt(archive.start());
        int last = Collections.max(archive.stripNumbers());
        Comic updated = comic;
        if (updated.getFirstStripNumber() == null || updated.getFirstStripNumber() > first) {
            updated = updated.toBuilder().firstStripNumber(first).startSource(StartSource.DETECTED).build();
        }
        if (updated.getLastStripNumber() == null || updated.getLastStripNumber() < last) {
            updated = updated.toBuilder().lastStripNumber(last).build();
        }
        return updated;
    }
}
