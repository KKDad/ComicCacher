package org.stapledon.common.dto;

import java.time.OffsetDateTime;

/**
 * The first failed attempt at a comic's strip for a date. {@code attemptedAt} is in UTC, and null when the failed record was
 * written before attempt times were kept.
 */
public record FirstFailure(ComicRetrievalStatus status, OffsetDateTime attemptedAt) {
}
