package org.stapledon.common.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Optional;

import lombok.Builder;
import lombok.Data;

/**
 * Records information about a comic retrieval attempt.
 */
@Data
@Builder(toBuilder = true)
public class ComicRetrievalRecord {
    /**
     * Unique identifier for this record: "{comicId}_{yyyy-MM-dd}", "{comicId}_strip-{number}" for a failed numbered strip, or
     * "{comicName}_{yyyy-MM-dd}" for records written before the comic id was kept. Treat it as opaque.
     */
    private final String id;

    /**
     * The comic's id (null on records written before it was kept).
     */
    private final Integer comicId;

    private final String comicName;

    /**
     * The strip's date. Null for a numbered strip that was asked for by number and failed: its date is only known from the strip.
     */
    private final LocalDate comicDate;

    /**
     * The strip's number, for a numbered comic (null when it isn't known, and on records written before it was kept).
     */
    private final Integer stripNumber;

    private final String source;

    private final ComicRetrievalStatus status;

    private final String errorMessage;

    private final long retrievalDurationMs;

    private final Long imageSize;

    private final Integer httpStatusCode;

    /**
     * When the attempt was made, in UTC (null on records written before it was kept). The repository stamps it on save.
     */
    private final OffsetDateTime attemptedAt;

    /**
     * How many attempts have been made at this comic's strip for this date (null on records written before it was kept). The
     * repository sets it on save.
     */
    private final Integer attempts;

    /**
     * The first failed attempt, kept when a later attempt replaces the record. Null when none has failed, and on records written
     * before it was kept. The repository sets it on save.
     */
    private final FirstFailure firstFailure;

    /**
     * Factory method to create a successful record.
     */
    public static ComicRetrievalRecord success(
            Integer comicId, String comicName, LocalDate comicDate,
            String source, long retrievalDurationMs, Long imageSize) {
        return ComicRetrievalRecord.builder()
                .id(generateId(comicId, comicName, comicDate))
                .comicId(comicId)
                .comicName(comicName)
                .comicDate(comicDate)
                .source(source)
                .status(ComicRetrievalStatus.SUCCESS)
                .retrievalDurationMs(retrievalDurationMs)
                .imageSize(imageSize)
                .build();
    }

    /**
     * Factory method to create a failed record.
     */
    public static ComicRetrievalRecord failure(
            Integer comicId, String comicName, LocalDate comicDate,
            String source, ComicRetrievalStatus status, String errorMessage,
            long retrievalDurationMs, Integer httpStatusCode) {
        return ComicRetrievalRecord.builder()
                .id(generateId(comicId, comicName, comicDate))
                .comicId(comicId)
                .comicName(comicName)
                .comicDate(comicDate)
                .source(source)
                .status(status)
                .errorMessage(errorMessage)
                .retrievalDurationMs(retrievalDurationMs)
                .httpStatusCode(httpStatusCode)
                .build();
    }

    /**
     * A record of a failed download: by number when the strip was asked for by number, otherwise by date.
     */
    public static ComicRetrievalRecord failure(ComicDownloadRequest request, ComicRetrievalStatus status, String errorMessage, long retrievalDurationMs,
            Integer httpStatusCode) {
        return Optional.ofNullable(request.getStripNumber())
                .map(number -> stripFailure(request.getComicId(), request.getComicName(), number, request.getSource(), status, errorMessage,
                        retrievalDurationMs, httpStatusCode))
                .orElseGet(() -> failure(request.getComicId(), request.getComicName(), request.getDate(), request.getSource(), status, errorMessage,
                        retrievalDurationMs, httpStatusCode));
    }

    /**
     * A record of a numbered strip that was asked for by number and failed. It has no date, so it is never taken for a day's result.
     */
    public static ComicRetrievalRecord stripFailure(
            Integer comicId, String comicName, int stripNumber,
            String source, ComicRetrievalStatus status, String errorMessage,
            long retrievalDurationMs, Integer httpStatusCode) {
        return failure(comicId, comicName, null, source, status, errorMessage, retrievalDurationMs, httpStatusCode).toBuilder()
                .id(comicId + "_strip-" + stripNumber)
                .stripNumber(stripNumber)
                .build();
    }

    /**
     * Generates a unique ID for this record.
     */
    private static String generateId(Integer comicId, String comicName, LocalDate comicDate) {
        return (comicId != null ? comicId.toString() : comicName) + "_" + comicDate;
    }
}
