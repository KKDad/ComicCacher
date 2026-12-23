package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.source.BackfillMode;

/**
 * Fills only the last few days, newest first across every comic, and never looks further back. For a source that serves nothing older for free and
 * tolerates few requests (GoComics), the window is its {@code max-days-back}, and once it refuses us it is left alone for the rest of the day. It is also
 * how the {@code recent-days} of a comic whose whole archive is wanted are filled: {@link ArchiveBackfillStrategy} fetches the rest.
 */
@Component
@RequiredArgsConstructor
class WindowBackfillStrategy implements BackfillStrategy {

    private final BackfillCandidates candidates;
    private final BackfillConfigurationService config;
    private final BackfillStateService backfillState;
    private final MissingDates missingDates;

    @Override
    public List<BackfillTask> select(String source, List<Comic> comics, int budget, BackfillScan scan) {
        LocalDate oldest = candidates.usualMode(source) == BackfillMode.WINDOW
                ? config.getEarliestAllowedDate(source, missingDates.today())
                : missingDates.oldestRecent(source);
        return missingDates.newestFirst(comics, oldest, comic -> MissingDates.startOrLater(comic, oldest), budget, scan);
    }

    @Override
    public void learn(BackfillTask task, BackfillOutcome outcome) {
        if (task instanceof DateBackfillTask(var comic, var date)) {
            if (outcome == BackfillOutcome.SAVED) {
                backfillState.recordSuccess(comic, date);
            } else if (outcome.isAnswer()) {
                backfillState.recordFailure(comic, date, outcome);
            }
        }
    }

    @Override
    public boolean isFailure(BackfillTask task, BackfillOutcome outcome) {
        return false;
    }

    @Override
    public void sourceStopped(String source) {
        if (candidates.usualMode(source) == BackfillMode.WINDOW) {
            backfillState.stopForToday(source);
        }
    }
}
