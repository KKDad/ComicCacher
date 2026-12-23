package org.stapledon.common.dto;

import java.time.LocalDate;
import java.util.List;

import lombok.Builder;
import lombok.Data;
import lombok.ToString;

/**
 * Data Transfer Object representing the result of a comic download operation.
 * Contains the downloaded image data and status information about the download.
 */
@Data
@Builder(toBuilder = true)
@ToString(onlyExplicitlyIncluded = true)
public class ComicDownloadResult {

    /**
     * Why a download failed, so callers can tell a missing strip from a transient problem.
     */
    public enum FailureKind {
        /** Anything else: network errors, exceptions, unknown problems. */
        ERROR,
        /** The source answered HTTP 429 (Too Many Requests). */
        RATE_LIMITED,
        /** The source refused the request (HTTP 403 Forbidden), typically its firewall blocking us. */
        BLOCKED,
        /** The source had nothing usable for the date (no image, empty or invalid image data, HTTP 404 or 410). */
        UNAVAILABLE
    }

    @ToString.Include
    private final ComicDownloadRequest request;

    private final byte[] imageData;

    @ToString.Include
    private final boolean successful;

    private final String errorMessage;

    /**
     * The actual publication date discovered from the page (for indexed comics).
     * Null for date-based comics where the date is already known from the request.
     */
    @ToString.Include
    private final LocalDate actualDate;

    /**
     * The strip number (for indexed comics). Null for date-based comics.
     */
    @ToString.Include
    private final Integer stripNumber;

    /**
     * The transcript and alt text the source gave with the strip. Never null: {@link StripText#NONE} when it gave none.
     */
    @Builder.Default
    private final StripText text = StripText.NONE;

    /**
     * The strip's images after {@link #imageData}, in order. Empty for a strip of one image.
     */
    @Builder.Default
    private final List<StripImageData> extraImages = List.of();

    /**
     * Why the download failed. Null only for successful results: a failure nobody classified is an {@link FailureKind#ERROR}.
     */
    @ToString.Include
    private final FailureKind failureKind;

    /**
     * HTTP status the source answered with when the failure came from an HTTP error (404, 429, 503...), otherwise null.
     */
    @ToString.Include
    private final Integer httpStatus;

    /**
     * What happened when the downloaded image was saved (for example a duplicate of another date). Null when the result was not saved.
     */
    @ToString.Include
    private final SaveResult.Outcome saveOutcome;

    /**
     * Factory method to create a successful result.
     */
    public static ComicDownloadResult success(ComicDownloadRequest request, byte[] imageData) {
        return success(request, imageData, StripText.NONE);
    }

    /**
     * A successful result with the text the source gave with the strip.
     */
    public static ComicDownloadResult success(ComicDownloadRequest request, byte[] imageData, StripText text) {
        return ComicDownloadResult.builder()
                .request(request)
                .imageData(imageData)
                .successful(true)
                .text(StripText.orNone(text))
                .build();
    }

    /**
     * Factory method to create a successful result with metadata from indexed comics.
     */
    public static ComicDownloadResult successWithMetadata(ComicDownloadRequest request, byte[] imageData,
            LocalDate actualDate, Integer stripNumber, StripText text) {
        return ComicDownloadResult.builder()
                .request(request)
                .imageData(imageData)
                .successful(true)
                .actualDate(actualDate)
                .stripNumber(stripNumber)
                .text(StripText.orNone(text))
                .build();
    }

    /**
     * A failure with no known cause, filed as {@link FailureKind#ERROR}.
     */
    public static ComicDownloadResult failure(ComicDownloadRequest request, String errorMessage) {
        return failure(request, errorMessage, FailureKind.ERROR);
    }

    /**
     * Factory method to create a failed result with the reason it failed.
     */
    public static ComicDownloadResult failure(ComicDownloadRequest request, String errorMessage, FailureKind failureKind) {
        return ComicDownloadResult.builder()
                .request(request)
                .successful(false)
                .errorMessage(errorMessage)
                .failureKind(failureKind)
                .build();
    }

    /**
     * A failure caused by an HTTP error response, keeping the status so it lands in the retrieval record.
     */
    public static ComicDownloadResult failure(ComicDownloadRequest request, String errorMessage, FailureKind failureKind, Integer httpStatus) {
        return ComicDownloadResult.builder()
                .request(request)
                .successful(false)
                .errorMessage(errorMessage)
                .failureKind(failureKind)
                .httpStatus(httpStatus)
                .build();
    }

    /**
     * True when the source rate-limited this download.
     */
    public boolean isRateLimited() {
        return failureKind == FailureKind.RATE_LIMITED;
    }

    /**
     * True when the source refused this download (HTTP 403).
     */
    public boolean isBlocked() {
        return failureKind == FailureKind.BLOCKED;
    }
}