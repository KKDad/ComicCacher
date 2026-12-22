package org.stapledon.common.dto;

import java.time.OffsetDateTime;

import lombok.Builder;
import lombok.Data;
import lombok.ToString;

/**
 * Metadata about an individual comic image.
 * Stored as a sidecar JSON file alongside each image.
 */
@Data
@Builder(toBuilder = true)
@ToString(onlyExplicitlyIncluded = true)
public class ImageMetadata {
    @ToString.Include
    private final int comicId;

    @ToString.Include
    private final String comicName;

    /**
     * Absolute path to the image file.
     */
    @ToString.Include
    private final String filePath;

    @ToString.Include
    private final ImageFormat format;

    @ToString.Include
    private final int width;

    @ToString.Include
    private final int height;

    private final long sizeInBytes;

    private final ColorMode colorMode;

    /**
     * Percentage of pixels sampled for color detection (0.0 - 100.0).
     */
    private final double samplePercentage;

    private final OffsetDateTime captureTimestamp;

    private final String sourceUrl;

    private final String transcript;

    /**
     * Alt (hover) text the source gave with the image (if available). Missing in sidecars written before it was captured.
     */
    private final String altText;

    /**
     * Enum representing the color mode of an image.
     */
    public enum ColorMode {
        /**
         * Image contains only grayscale pixels (no color).
         */
        GRAYSCALE,

        /**
         * Image contains colored pixels.
         */
        COLOR,

        /**
         * Could not determine color mode.
         */
        UNKNOWN
    }

    /**
     * Returns a ComicIdentifier for this metadata.
     */
    public ComicIdentifier getComicIdentifier() {
        return new ComicIdentifier(comicId, comicName);
    }
}
