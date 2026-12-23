package org.stapledon.engine.batch;

import java.util.Optional;

import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.SaveResult;

/**
 * What one backfill download came to, as far as deciding whether to try again goes.
 */
public enum BackfillOutcome {

    /** Downloaded and stored. */
    SAVED,

    /** The image is another date's, or the strip's date already has a strip. */
    DUPLICATE,

    /** The source answered, and doesn't have the strip. */
    UNAVAILABLE,

    /** The download failed in a way that may pass, such as a timeout. */
    ERROR,

    /** Downloaded, but it couldn't be stored; or, for a date, it was stored meanwhile. */
    NOT_SAVED,

    /** The source turned us away (HTTP 429 or 403), which says nothing about the strip. */
    REFUSED;

    /**
     * True when the source answered with something that can't be stored as this strip, and likely will again.
     */
    boolean isAnswer() {
        return this == UNAVAILABLE || this == DUPLICATE;
    }

    /**
     * Reads a download's result; empty when nothing was saved.
     */
    static BackfillOutcome of(Optional<ComicDownloadResult> download) {
        return download.map(BackfillOutcome::of).orElse(NOT_SAVED);
    }

    private static BackfillOutcome of(ComicDownloadResult result) {
        if (result.isRateLimited() || result.isBlocked()) {
            return REFUSED;
        }
        if (result.isSuccessful()) {
            return result.getSaveOutcome() == SaveResult.Outcome.DUPLICATE_SKIPPED ? DUPLICATE : SAVED;
        }
        return result.getFailureKind() == ComicDownloadResult.FailureKind.UNAVAILABLE ? UNAVAILABLE : ERROR;
    }
}
