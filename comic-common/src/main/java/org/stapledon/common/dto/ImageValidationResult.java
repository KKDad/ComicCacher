package org.stapledon.common.dto;

import lombok.Builder;
import lombok.Data;

/**
 * Data Transfer Object representing the result of an image validation operation.
 * Contains validation status, format information, dimensions, and error details if validation failed.
 */
@Data
@Builder
public class ImageValidationResult {
    private final boolean valid;

    private final String errorMessage;

    private final ImageFormat format;

    private final int width;

    private final int height;

    private final long sizeInBytes;

    /**
     * Factory method to create a successful validation result.
     */
    public static ImageValidationResult success(ImageFormat format, int width, int height, long sizeInBytes) {
        return ImageValidationResult.builder()
                .valid(true)
                .format(format)
                .width(width)
                .height(height)
                .sizeInBytes(sizeInBytes)
                .build();
    }

    /**
     * Factory method to create a failed validation result.
     */
    public static ImageValidationResult failure(String errorMessage) {
        return ImageValidationResult.builder()
                .valid(false)
                .errorMessage(errorMessage)
                .format(ImageFormat.UNKNOWN)
                .width(0)
                .height(0)
                .sizeInBytes(0)
                .build();
    }
}
