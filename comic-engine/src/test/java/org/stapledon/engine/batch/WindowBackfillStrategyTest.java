package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.source.BackfillMode;

@ExtendWith(MockitoExtension.class)
class WindowBackfillStrategyTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 20);

    @Mock
    private BackfillCandidates candidates;
    @Mock
    private BackfillConfigurationService config;
    @Mock
    private BackfillStateService backfillState;
    @Mock
    private MissingDates missingDates;

    @InjectMocks
    private WindowBackfillStrategy strategy;

    private final Comic comic = new Comic();

    @ParameterizedTest
    @CsvSource({"WINDOW, 1", "HISTORY, 0"})
    void onlyASourceWithAWindowIsLeftAloneForTheDay(BackfillMode usualMode, int stops) {
        when(candidates.usualMode("gocomics")).thenReturn(usualMode);

        strategy.sourceStopped("gocomics");

        verify(backfillState, times(stops)).stopForToday("gocomics");
    }

    @ParameterizedTest
    @EnumSource(value = BackfillOutcome.class, names = {"UNAVAILABLE", "DUPLICATE"})
    void remembersAMissingDateWithoutLearningAHorizon(BackfillOutcome outcome) {
        strategy.learn(new DateBackfillTask(comic, DATE), outcome);

        verify(backfillState).recordFailure(comic, DATE, outcome);
    }

    @ParameterizedTest
    @EnumSource(value = BackfillOutcome.class, names = {"ERROR", "NOT_SAVED"})
    void learnsNothingFromAFailureThatMayPass(BackfillOutcome outcome) {
        DateBackfillTask task = new DateBackfillTask(comic, DATE);

        strategy.learn(task, outcome);

        verifyNoInteractions(backfillState);
        assertThat(strategy.isFailure(task, outcome)).isFalse();
    }

    @Test
    void forgetsTheFailuresOfADateThatIsSaved() {
        strategy.learn(new DateBackfillTask(comic, DATE), BackfillOutcome.SAVED);

        verify(backfillState).recordSuccess(comic, DATE);
    }
}
