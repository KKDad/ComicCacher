package org.stapledon.engine.batch;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * What the comic backfill has learned between runs, persisted to {@code backfill-state.json} in the cache root.
 * <ul>
 * <li>Per source: the learned history horizon (how many days back the source still serves strips), today's attempt count, and the day it was last stopped.</li>
 * <li>Per comic: a learned horizon date, dates and strips that keep failing, and how much of its full archive is done.</li>
 * </ul>
 * Map keys are strings (source name, comic id, ISO date) so the file stays readable and Gson needs no key adapters.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BackfillState {

    @Builder.Default
    private Map<String, SourceState> sources = new HashMap<>();

    @Builder.Default
    private Map<String, ComicState> comics = new HashMap<>();

    /**
     * Learned facts about one source.
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class SourceState {
        /** Days back the source still serves strips; null when not learned. */
        private Integer horizonDays;

        /** When the horizon was learned. */
        private OffsetDateTime horizonDetectedAt;

        /** The day {@link #attemptsOnDate} counts. */
        private LocalDate attemptDate;

        /** Backfill downloads attempted against this source on {@link #attemptDate}. */
        private int attemptsOnDate;

        /** The day the source refused so much that it is asked for nothing more until the next; null when it hasn't. */
        private LocalDate stoppedOn;
    }

    /**
     * Learned facts about one comic.
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ComicState {
        private String name;

        private String source;

        /** Dates on or before this are not scanned; null when not learned. */
        private LocalDate horizonDate;

        /** When the horizon was learned. */
        private OffsetDateTime horizonDetectedAt;

        /** Different dates in a row, older than the recent window, that came back unavailable. */
        private int consecutiveOldFailures;

        /** Newest date in the current run of {@link #consecutiveOldFailures}. */
        private LocalDate consecutiveOldFailuresNewest;

        /** Failures by ISO date. */
        @Builder.Default
        private Map<String, Failure> failures = new HashMap<>();

        /** Failures by strip number, for a numbered comic. */
        @Builder.Default
        private Map<String, Failure> stripFailures = new HashMap<>();

        /** The part of the comic's full archive that is done; null until all of it is. */
        private ArchiveState archive;
    }

    /**
     * A full archive in which every strip is stored or given up. Positions are ISO dates, or strip numbers for a numbered comic.
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ArchiveState {
        /** When the archive was first complete. */
        private OffsetDateTime completedAt;

        /** The comic's first strip when the archive was completed. */
        private String start;

        /** The newest strip the archive is complete up to. */
        private String through;
    }

    /**
     * Repeated failures for one comic on one date or strip number.
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Failure {
        private int count;

        /** The {@link BackfillOutcome} it failed with. */
        private String lastOutcome;

        private OffsetDateTime lastAttempt;

        /** Failed while the full archive was fetched, so it never expires. */
        private boolean archive;
    }
}
