package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.management.StripDownloadService;
import org.stapledon.engine.source.BackfillMode;

/**
 * Picks and downloads the strips ComicBackfillJob fills in: recent days for every comic, and older gaps for those whose source allows it. Only active
 * comics whose source has backfill enabled are looked at, and {@link BackfillCandidates#modeOf} decides each one's {@link BackfillStrategy}. The rest of a
 * full archive is {@link ArchiveBackfillService}'s.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ComicBackfillService {

    private final BackfillCandidates candidates;
    private final BackfillConfigurationService config;
    private final BackfillStateService backfillState;
    private final DownloaderFacade downloaderFacade;
    private final HistoryBackfillStrategy historyStrategy;
    private final StoredStripMemory storedStrips;
    private final StripDownloadService stripDownloads;
    private final WindowBackfillStrategy windowStrategy;

    /**
     * Picks this run's backfill tasks, in the order they should run. When sourceFilter is non-null and not "ALL", only comics from that source are
     * considered; when comicId is non-null, only that comic. Each source gets at most {@code max-per-run}, further capped by what is left of
     * {@code max-per-day}.
     */
    public List<BackfillTask> findMissingStrips(String sourceFilter, Integer comicId) {
        log.info("Scanning for missing comic strips (sourceFilter={}, comic={})", sourceFilter, comicId);
        List<BackfillTask> tasks = selectTasks(sourceFilter, comicId, BackfillScan.forRun(), Integer.MAX_VALUE);
        log.info("Total missing strips found: {}", tasks.size());
        return tasks;
    }

    /**
     * True when a run would have anything to do. Uses only local storage and backfill state: it never calls a source, so it can gate scheduled runs cheaply.
     * Indexed comics whose latest strip number isn't known yet are not counted, because finding it needs a web request.
     */
    public boolean hasMissingStrips(String sourceFilter) {
        return !selectTasks(sourceFilter, null, BackfillScan.localOnly(), 1).isEmpty();
    }

    /**
     * Starts a run, with no source stopped yet.
     */
    public BackfillRun newRun() {
        return new BackfillRun(stripDownloads, backfillState, config.getMaxConsecutiveFailures());
    }

    /**
     * How a comic's strips are picked here, and what their downloads teach.
     */
    public BackfillStrategy strategyFor(Comic comic) {
        return candidates.modeOf(comic) == BackfillMode.HISTORY ? historyStrategy : windowStrategy;
    }

    private List<BackfillTask> selectTasks(String sourceFilter, Integer comicId, BackfillScan scan, int stopAfter) {
        List<BackfillTask> tasks = new ArrayList<>();
        for (Map.Entry<String, List<Comic>> entry : candidates.bySource(sourceFilter, comicId).entrySet()) {
            String source = entry.getKey();
            int budget = Math.min(candidates.budget(source, config.getMaxPerRunForSource(source)), stopAfter - tasks.size());
            if (budget <= 0) {
                continue;
            }
            List<BackfillTask> sourceTasks = selectSourceTasks(source, entry.getValue(), budget, scan);
            if (scan.isNetworkAllowed()) {
                logSourceTasks(source, sourceTasks, budget);
            }
            tasks.addAll(sourceTasks);
        }
        storedStrips.logSummary(scan);
        return tasks;
    }

    private List<BackfillTask> selectSourceTasks(String source, List<Comic> comics, int budget, BackfillScan scan) {
        Map<BackfillStrategy, List<Comic>> byStrategy = new LinkedHashMap<>();
        for (Comic comic : comics) {
            // An indexed comic's archive reaches up to its newest strip, so nothing of it is left to do here
            if (candidates.modeOf(comic) != BackfillMode.ARCHIVE || !downloaderFacade.isIndexedSource(source)) {
                byStrategy.computeIfAbsent(strategyFor(comic), _ -> new ArrayList<>()).add(comic);
            }
        }
        List<BackfillTask> tasks = new ArrayList<>();
        byStrategy.forEach((strategy, theirs) -> {
            if (tasks.size() < budget) {
                tasks.addAll(strategy.select(source, theirs, budget - tasks.size(), scan));
            }
        });
        return tasks;
    }

    private static void logSourceTasks(String source, List<BackfillTask> tasks, int budget) {
        Map<String, Integer> perComic = new LinkedHashMap<>();
        for (BackfillTask task : tasks) {
            perComic.merge(task.comic().getName(), 1, Integer::sum);
        }
        int running = 0;
        for (Map.Entry<String, Integer> e : perComic.entrySet()) {
            running += e.getValue();
            log.info("Found {} missing strips for {} (source '{}': {}/{})", e.getValue(), e.getKey(), source, running, budget);
        }
    }
}
