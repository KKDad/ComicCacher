package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.batch.BackfillState.ArchiveState;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.batch.BackfillTask.StripBackfillTask;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.storage.ComicIndexService;

/**
 * Fetches every strip back to a comic's first, newest first, and then never looks at them again. Once each one is stored or given up, the archive is
 * recorded as complete up to its newest strip, and later scans start after that. It is reopened when the comic turns out to start earlier.
 * <p>
 * An indexed comic's archive reaches up to its newest strip. A daily comic's ends before the {@code recent-days}, which {@link WindowBackfillStrategy}
 * fills. A strip given up here stays given up until an admin asks for it again.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class ArchiveBackfillStrategy implements BackfillStrategy {

    private final BackfillStateService backfillState;
    private final ComicIndexService dateIndex;
    private final DownloaderFacade downloaderFacade;
    private final MissingDates missingDates;
    private final NumberedStrips numberedStrips;
    private final StoredStripMemory storedStrips;

    /**
     * Picks the newest missing strips, and records an archive with none as complete.
     */
    @Override
    public List<BackfillTask> select(String source, List<Comic> comics, int budget, BackfillScan scan) {
        List<BackfillTask> tasks = new ArrayList<>();
        for (Comic comic : comics) {
            if (tasks.size() < budget) {
                int left = budget - tasks.size();
                open(comic, scan).ifPresent(archive -> tasks.addAll(missing(archive, left)));
            }
        }
        return tasks;
    }

    @Override
    public void learn(BackfillTask task, BackfillOutcome outcome) {
        if (outcome != BackfillOutcome.SAVED) {
            backfillState.recordArchiveFailure(task, outcome);
            return;
        }
        switch (task) {
            case DateBackfillTask(var comic, var date) -> backfillState.recordSuccess(comic, date);
            case StripBackfillTask(var comic, var stripNumber) -> backfillState.recordStripSuccess(comic, stripNumber);
        }
    }

    /**
     * A daily comic's archive is full of dates without a strip, so only a failed download counts. Numbers have no such gaps: several missing in a row
     * more likely mean the site has changed, and stopping keeps the rest of the archive from being given up.
     */
    @Override
    public boolean isFailure(BackfillTask task, BackfillOutcome outcome) {
        return switch (outcome) {
            case ERROR, NOT_SAVED -> true;
            case UNAVAILABLE -> task instanceof StripBackfillTask;
            case SAVED, DUPLICATE, REFUSED -> false;
        };
    }

    /**
     * How many strips a comic's archive still lacks, going by the index of stored strips; empty while its first or newest strip isn't known. Never calls a
     * source and changes nothing.
     */
    Optional<Integer> stripsLeft(Comic comic) {
        return open(comic, BackfillScan.localOnly()).map(archive -> {
            int from = backfillState.completedArchive(comic)
                    .filter(done -> archive.first() >= archive.position(done.getStart()))
                    .map(done -> archive.position(done.getThrough()) + 1)
                    .orElse(archive.first());
            return (int) IntStream.rangeClosed(from, archive.newest())
                    .filter(archive::isUnindexed)
                    .filter(position -> !backfillState.isArchiveGivenUp(archive.task(position)))
                    .count();
        });
    }

    private List<BackfillTask> missing(Archive archive, int budget) {
        Comic comic = archive.comic();
        Optional<ArchiveState> completed = backfillState.completedArchive(comic);
        if (completed.isPresent() && archive.first() < archive.position(completed.get().getStart())) {
            log.info("Reopening the archive of {}: it starts at {}, before {}", comic.getName(), archive.label(archive.first()), completed.get().getStart());
            backfillState.reopenArchive(comic);
            completed = Optional.empty();
        }
        int from = completed.map(done -> archive.position(done.getThrough()) + 1).orElse(archive.first());
        List<BackfillTask> tasks = new ArrayList<>();
        for (int position = archive.newest(); position >= from && tasks.size() < budget; position--) {
            if (archive.isMissing(position)) {
                BackfillTask task = archive.task(position);
                if (!backfillState.isArchiveGivenUp(task)) {
                    tasks.add(task);
                }
            }
        }
        if (tasks.isEmpty() && (completed.isEmpty() || archive.newest() >= from)) {
            backfillState.recordArchiveComplete(comic, archive.label(archive.first()), archive.label(archive.newest()));
        }
        return tasks;
    }

    /**
     * The comic's archive, or empty while something needed to walk it isn't known: its first strip, its newest number, or which numbers are stored.
     */
    private Optional<Archive> open(Comic comic, BackfillScan scan) {
        if (downloaderFacade.isIndexedSource(comic.getSource())) {
            if (comic.getFirstStripNumber() == null) {
                log.debug("The archive of {} waits for its first strip number", comic.getName());
                return Optional.empty();
            }
            return numberedStrips.latest(comic, scan)
                    .flatMap(newest -> numberedStrips.stored(comic).map(stored -> new NumberedArchive(comic, newest, stored)));
        }
        if (comic.getSourceStartDate() == null) {
            log.debug("The archive of {} waits for its start date", comic.getName());
            return Optional.empty();
        }
        Set<LocalDate> stored = new HashSet<>(dateIndex.getAvailableDates(comic.getId(), comic.getName()));
        return Optional.of(new DatedArchive(comic, missingDates.oldestRecent(comic.getSource()).minusDays(1), stored, scan));
    }

    /**
     * An archive as a run of positions, from its first strip to its newest.
     */
    private sealed interface Archive {
        Comic comic();

        int first();

        int newest();

        /** True when a strip is due at this position and the index of stored strips lacks it. */
        boolean isUnindexed(int position);

        /** True when the strip is missing even if the index is out of date. */
        default boolean isMissing(int position) {
            return isUnindexed(position);
        }

        BackfillTask task(int position);

        /** The position as it is written to the state file: a date or a number. */
        String label(int position);

        /** The position a {@link #label} stands for. */
        int position(String label);
    }

    private record NumberedArchive(Comic comic, int newest, Set<Integer> stored) implements Archive {
        @Override
        public int first() {
            return comic.getFirstStripNumber();
        }

        @Override
        public boolean isUnindexed(int position) {
            return !stored.contains(position);
        }

        @Override
        public BackfillTask task(int position) {
            return new StripBackfillTask(comic, position);
        }

        @Override
        public String label(int position) {
            return String.valueOf(position);
        }

        @Override
        public int position(String label) {
            return Integer.parseInt(label);
        }
    }

    /**
     * Positions are days since 1970. A date missing from the index is checked on disk before it counts as missing.
     */
    private final class DatedArchive implements Archive {
        private final Comic comic;
        private final LocalDate newest;
        private final Set<LocalDate> stored;
        private final BackfillScan scan;

        private DatedArchive(Comic comic, LocalDate newest, Set<LocalDate> stored, BackfillScan scan) {
            this.comic = comic;
            this.newest = newest;
            this.stored = stored;
            this.scan = scan;
        }

        @Override
        public Comic comic() {
            return comic;
        }

        @Override
        public int first() {
            return Math.toIntExact(comic.getSourceStartDate().toEpochDay());
        }

        @Override
        public int newest() {
            return Math.toIntExact(newest.toEpochDay());
        }

        @Override
        public boolean isUnindexed(int position) {
            LocalDate date = LocalDate.ofEpochDay(position);
            return MissingDates.publishesOn(comic, date) && !stored.contains(date);
        }

        @Override
        public boolean isMissing(int position) {
            return isUnindexed(position) && !storedStrips.isStored(comic, LocalDate.ofEpochDay(position), false, scan);
        }

        @Override
        public BackfillTask task(int position) {
            return new DateBackfillTask(comic, LocalDate.ofEpochDay(position));
        }

        @Override
        public String label(int position) {
            return LocalDate.ofEpochDay(position).toString();
        }

        @Override
        public int position(String label) {
            return Math.toIntExact(LocalDate.parse(label).toEpochDay());
        }
    }
}
