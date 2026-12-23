package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.source.BackfillMode;
import org.stapledon.engine.source.ComicSource;
import org.stapledon.engine.source.SourceRegistry;

/**
 * Which comics may be backfilled, how each one is, and how much may be asked of its source.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BackfillCandidates {

    private static final String ALL_SOURCES = "ALL";

    private final ComicRecordService comicRecords;
    private final BackfillConfigurationService config;
    private final SourceRegistry sources;
    private final BackfillStateService backfillState;

    /**
     * The comics to backfill, by source: active, from a source with backfill enabled, and matching the filters. A null or "ALL" source and a null comic id
     * filter nothing.
     */
    Map<String, List<Comic>> bySource(String sourceFilter, Integer comicId) {
        Map<String, List<Comic>> bySource = new LinkedHashMap<>();
        for (Comic comic : comicRecords.getAllComics()) {
            if (isEligible(comic) && (isEverySource(sourceFilter) || sourceFilter.equalsIgnoreCase(comic.getSource())) && (comicId == null || comic.getId() == comicId)) {
                bySource.computeIfAbsent(comic.getSource(), _ -> new ArrayList<>()).add(comic);
            }
        }
        return bySource;
    }

    /**
     * How this comic is backfilled: its whole archive when that is wanted and its source can serve it, otherwise its source's usual way.
     */
    public BackfillMode modeOf(Comic comic) {
        return isArchiveAvailable(comic) && isArchiveWanted(comic) ? BackfillMode.ARCHIVE : usualMode(comic.getSource());
    }

    /**
     * Whether this comic's source can serve its whole archive.
     */
    boolean isArchiveAvailable(Comic comic) {
        return sources.find(comic.getSource()).map(ComicSource::archiveAvailable).orElse(false);
    }

    /**
     * Whether a comic's archive should still be fetched, as it is configured now: a run lasts hours, and it may be switched off or deleted meanwhile.
     */
    boolean isArchiveStillWanted(int comicId) {
        return comicRecords.getComic(comicId).filter(comic -> isEligible(comic) && modeOf(comic) == BackfillMode.ARCHIVE).isPresent();
    }

    /**
     * How a source's comics are backfilled unless their whole archive is wanted.
     */
    BackfillMode usualMode(String source) {
        return sources.find(source).map(ComicSource::backfillMode).orElse(BackfillMode.HISTORY);
    }

    /**
     * What a run may still ask of a source: {@code maxPerRun}, capped by what is left of the optional {@code max-per-day}, and nothing once the source has
     * been stopped for the day.
     */
    int budget(String source, int maxPerRun) {
        if (backfillState.isStoppedToday(source)) {
            log.debug("Source '{}' refused a backfill earlier today; asking it for nothing more until tomorrow", source);
            return 0;
        }
        int perDay = config.getMaxPerDayForSource(source);
        if (perDay <= 0) {
            return maxPerRun;
        }
        int left = Math.max(0, perDay - backfillState.attemptsToday(source));
        if (left == 0) {
            log.debug("Source '{}' reached its daily limit of {} backfill downloads", source, perDay);
        }
        return Math.min(maxPerRun, left);
    }

    /**
     * True when a job's "source" parameter names no one source.
     */
    static boolean isEverySource(String sourceFilter) {
        return sourceFilter == null || sourceFilter.isBlank() || ALL_SOURCES.equalsIgnoreCase(sourceFilter);
    }

    /**
     * What an admin chose for the comic, or else its source's setting.
     */
    private boolean isArchiveWanted(Comic comic) {
        return Optional.ofNullable(comic.getFullArchive()).orElseGet(() -> config.isFullArchiveForSource(comic.getSource()));
    }

    private boolean isEligible(Comic comic) {
        return comic.isActive() && comic.getSource() != null && !comic.getSource().isEmpty() && config.isSourceEnabled(comic.getSource());
    }
}
