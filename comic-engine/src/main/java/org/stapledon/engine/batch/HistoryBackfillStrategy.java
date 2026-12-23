package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.batch.BackfillTask.StripBackfillTask;
import org.stapledon.engine.downloader.DownloaderFacade;

/**
 * Fills recent days first, then older gaps a few at a time.
 * <p>
 * For daily comics:
 * <ol>
 * <li><b>Recent pass:</b> the last {@code recent-days} days, newest first, across every comic. These are the strips most likely to fall behind a source's
 * history paywall, so they go first.</li>
 * <li><b>History pass:</b> older gaps, round-robin one per comic per round, newest first, so no comic takes the whole budget. A comic's pass ends after
 * {@code max-consecutive-failures} missing strips in a row: it likely didn't exist that far back.</li>
 * </ol>
 * Both stop at the source's {@code max-days-back}, the comic's start, and the history horizon {@link BackfillStateService} has learned.
 * <p>
 * An indexed comic is walked from its newest strip down to its first, as far as the budget goes.
 */
@Component
@RequiredArgsConstructor
class HistoryBackfillStrategy implements BackfillStrategy {

    private final BackfillConfigurationService config;
    private final BackfillStateService backfillState;
    private final DownloaderFacade downloaderFacade;
    private final MissingDates missingDates;
    private final NumberedStrips numberedStrips;
    private final StoredStripMemory storedStrips;

    @Override
    public List<BackfillTask> select(String source, List<Comic> comics, int budget, BackfillScan scan) {
        return downloaderFacade.isIndexedSource(source) ? selectNumbers(comics, budget, scan) : selectDates(source, comics, budget, scan);
    }

    @Override
    public void learn(BackfillTask task, BackfillOutcome outcome) {
        switch (task) {
            case DateBackfillTask(var comic, var date) -> {
                if (outcome == BackfillOutcome.SAVED) {
                    backfillState.recordSuccess(comic, date);
                } else if (outcome.isAnswer()) {
                    backfillState.recordUnavailable(comic, date, outcome);
                }
            }
            case StripBackfillTask(var comic, var stripNumber) -> {
                if (outcome == BackfillOutcome.SAVED) {
                    backfillState.recordStripSuccess(comic, stripNumber);
                } else if (outcome.isAnswer() || outcome == BackfillOutcome.ERROR) {
                    backfillState.recordStripFailure(comic, stripNumber, outcome);
                }
            }
        }
    }

    /**
     * Only a numbered strip's failure counts. A date's history pass is already short, and a recent date missing at one comic says nothing about the next.
     */
    @Override
    public boolean isFailure(BackfillTask task, BackfillOutcome outcome) {
        return task instanceof StripBackfillTask && outcome != BackfillOutcome.SAVED && outcome != BackfillOutcome.DUPLICATE;
    }

    private List<BackfillTask> selectNumbers(List<Comic> comics, int budget, BackfillScan scan) {
        List<BackfillTask> tasks = new ArrayList<>();
        for (Comic comic : comics) {
            if (tasks.size() >= budget) {
                break;
            }
            tasks.addAll(selectNumbers(comic, budget - tasks.size(), scan));
        }
        return tasks;
    }

    private List<BackfillTask> selectNumbers(Comic comic, int budget, BackfillScan scan) {
        Optional<Integer> latest = numberedStrips.latest(comic, scan);
        Optional<Set<Integer>> stored = latest.flatMap(_ -> numberedStrips.stored(comic));
        List<BackfillTask> tasks = new ArrayList<>();
        if (stored.isEmpty()) {
            return tasks;
        }
        int first = Optional.ofNullable(comic.getFirstStripNumber()).orElse(1);
        for (int number = latest.get(); number >= first && tasks.size() < budget; number--) {
            if (!stored.get().contains(number) && !backfillState.isStripGivenUp(comic, number)) {
                tasks.add(new StripBackfillTask(comic, number));
            }
        }
        return tasks;
    }

    private List<BackfillTask> selectDates(String source, List<Comic> comics, int budget, BackfillScan scan) {
        LocalDate oldestRecent = missingDates.oldestRecent(source);
        List<BackfillTask> tasks = new ArrayList<>(missingDates.newestFirst(comics, oldestRecent, this::floor, budget, scan));

        List<HistoryWalk> walks = new ArrayList<>(comics.stream().map(comic -> new HistoryWalk(comic, oldestRecent.minusDays(1), scan)).toList());
        while (tasks.size() < budget && !walks.isEmpty()) {
            Iterator<HistoryWalk> round = walks.iterator();
            while (round.hasNext() && tasks.size() < budget) {
                HistoryWalk walk = round.next();
                walk.nextGap().ifPresentOrElse(date -> tasks.add(new DateBackfillTask(walk.comic, date)), round::remove);
            }
        }
        return tasks;
    }

    /**
     * The oldest date to ask for: the source's limit, or later where the comic starts or the source has been learned to stop. A start date that is known
     * lets backfill reach past the oldest stored strip.
     */
    private LocalDate floor(Comic comic) {
        LocalDate start = MissingDates.startOrLater(comic, config.getEarliestAllowedDate(comic.getSource(), missingDates.today()));
        return backfillState.horizonFloor(comic)
                .filter(horizon -> !horizon.isBefore(start))
                .map(horizon -> horizon.plusDays(1))
                .orElse(start);
    }

    /**
     * Walks one comic's dates older than the recent window.
     */
    private final class HistoryWalk {
        private final Comic comic;
        private final LocalDate oldest;
        private final BackfillScan scan;
        private final int maxInARow = config.getMaxConsecutiveFailures();
        private LocalDate cursor;
        private int missingInARow;

        private HistoryWalk(Comic comic, LocalDate from, BackfillScan scan) {
            this.comic = comic;
            this.oldest = floor(comic);
            this.scan = scan;
            this.cursor = from;
        }

        /**
         * The next older missing date, or empty when the walk is done.
         */
        Optional<LocalDate> nextGap() {
            while (missingInARow < maxInARow && !cursor.isBefore(oldest)) {
                LocalDate date = cursor;
                cursor = cursor.minusDays(1);
                if (!MissingDates.publishesOn(comic, date)) {
                    continue;
                }
                if (storedStrips.isStored(comic, date, false, scan)) {
                    missingInARow = 0;
                    continue;
                }
                missingInARow++;
                if (!backfillState.isGivenUp(comic, date)) {
                    return Optional.of(date);
                }
            }
            return Optional.empty();
        }
    }
}
