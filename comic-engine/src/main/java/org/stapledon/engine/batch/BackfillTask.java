package org.stapledon.engine.batch;

import java.time.LocalDate;

import org.stapledon.common.dto.Comic;

/**
 * One missing strip to fetch: a date of a daily comic, or a number of an indexed one.
 */
public sealed interface BackfillTask {

    /**
     * The comic this task is for.
     */
    Comic comic();

    /**
     * What is missing, for the logs: the date, or the strip number after a '#'.
     */
    String target();

    /**
     * A date to backfill for a daily comic.
     */
    record DateBackfillTask(Comic comic, LocalDate date) implements BackfillTask {
        @Override
        public String target() {
            return date.toString();
        }
    }

    /**
     * A strip number to backfill for an indexed comic.
     */
    record StripBackfillTask(Comic comic, int stripNumber) implements BackfillTask {
        @Override
        public String target() {
            return "#" + stripNumber;
        }
    }
}
