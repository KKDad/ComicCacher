package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;

/**
 * Finds the recent dates a daily comic is missing.
 */
@Component
@RequiredArgsConstructor
class MissingDates {

    private final BackfillConfigurationService config;
    private final BackfillStateService backfillState;
    private final StoredStripMemory storedStrips;
    private final Clock clock;

    LocalDate today() {
        return LocalDate.now(clock);
    }

    /**
     * The oldest of a source's {@code recent-days}, counting today.
     */
    LocalDate oldestRecent(String source) {
        return today().minusDays(config.getRecentDaysForSource(source) - 1L);
    }

    /**
     * Missing dates from today back to {@code oldest}, newest first across every comic: every comic's today, then every comic's yesterday, and so on.
     * A comic's dates before its {@code floor} are left out. The disk is always checked.
     */
    List<BackfillTask> newestFirst(List<Comic> comics, LocalDate oldest, Function<Comic, LocalDate> floor, int budget, BackfillScan scan) {
        Map<Comic, LocalDate> floors = new IdentityHashMap<>();
        comics.forEach(comic -> floors.put(comic, floor.apply(comic)));
        List<BackfillTask> tasks = new ArrayList<>();
        for (LocalDate date = today(); !date.isBefore(oldest) && tasks.size() < budget; date = date.minusDays(1)) {
            for (Comic comic : comics) {
                if (tasks.size() >= budget) {
                    break;
                }
                if (!date.isBefore(floors.get(comic)) && publishesOn(comic, date) && !storedStrips.isStored(comic, date, true, scan)
                        && !backfillState.isGivenUp(comic, date)) {
                    tasks.add(new DateBackfillTask(comic, date));
                }
            }
        }
        return tasks;
    }

    /**
     * The later of {@code limit} and where the comic starts: its first strip at its source when known, otherwise its oldest stored strip.
     */
    static LocalDate startOrLater(Comic comic, LocalDate limit) {
        LocalDate start = comic.getSourceStartDate() != null ? comic.getSourceStartDate() : comic.getOldest();
        return start != null && start.isAfter(limit) ? start : limit;
    }

    /**
     * Whether the comic's schedule has a strip on this date. A comic without a schedule is daily.
     */
    static boolean publishesOn(Comic comic, LocalDate date) {
        return comic.getPublicationDays() == null || comic.getPublicationDays().isEmpty() || comic.getPublicationDays().contains(date.getDayOfWeek());
    }
}
