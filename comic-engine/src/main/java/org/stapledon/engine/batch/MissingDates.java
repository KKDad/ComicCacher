package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.downloader.DownloaderFacade;

/**
 * Finds the recent dates a daily comic is missing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class MissingDates {

    private final BackfillConfigurationService config;
    private final BackfillStateService backfillState;
    private final DownloaderFacade downloaderFacade;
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
     * <p>
     * A strip its source still holds back is left out too, or the newest dates would use up every run. That takes a request, so a scan that may not make
     * one counts it as missing. When the source can't be asked, the rest of the dates wait for the next run.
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
                    try {
                        if (!isHeldBack(comic, date, scan)) {
                            tasks.add(new DateBackfillTask(comic, date));
                        }
                    } catch (IOException | RuntimeException e) {
                        log.warn("Couldn't ask {} which strips it still holds back; the rest of its recent dates wait for the next run: {}", comic.getSource(),
                                e.toString());
                        return tasks;
                    }
                }
            }
        }
        return tasks;
    }

    private boolean isHeldBack(Comic comic, LocalDate date, BackfillScan scan) throws IOException {
        return scan.isNetworkAllowed()
                && date.isAfter(today().minusDays(downloaderFacade.releaseDelayDays(comic.getSource())))
                && downloaderFacade.isHeldBack(comic.getSource(), date);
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
