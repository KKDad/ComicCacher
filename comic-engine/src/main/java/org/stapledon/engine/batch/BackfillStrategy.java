package org.stapledon.engine.batch;

import java.util.List;

import org.stapledon.common.dto.Comic;

/**
 * One way of filling a comic's gaps: which strips to ask for, and what an answer teaches. {@link BackfillCandidates#modeOf} decides which one a comic uses.
 */
public interface BackfillStrategy {

    /**
     * Picks at most {@code budget} missing strips of these comics, all from {@code source}, in the order to fetch them.
     */
    List<BackfillTask> select(String source, List<Comic> comics, int budget, BackfillScan scan);

    /**
     * Remembers what a download came to. Called for every outcome but {@link BackfillOutcome#REFUSED}.
     */
    void learn(BackfillTask task, BackfillOutcome outcome);

    /**
     * True when this outcome is a failure towards {@code max-consecutive-failures}, after which the rest of the comic's strips wait for the next run.
     */
    boolean isFailure(BackfillTask task, BackfillOutcome outcome);

    /**
     * Told when a source has refused enough requests that this run asks it for nothing more.
     */
    default void sourceStopped(String source) {
    }
}
