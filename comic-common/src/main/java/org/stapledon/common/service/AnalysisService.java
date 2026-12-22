package org.stapledon.common.service;

import org.stapledon.common.dto.ImageMetadata;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripText;

/**
 * Service for analyzing images to extract metadata.
 * Performs color mode detection and combines with validation results.
 */
public interface AnalysisService {
    /**
     * Analyzes image data in memory and creates comprehensive metadata, including the strip's transcript and alt text.
     * {@code sourceUrl} may be null, and so may {@code text} when the source gave none. An image that can't be decoded gets the color mode UNKNOWN.
     */
    ImageMetadata analyzeImage(int comicId, String comicName, byte[] imageData, String filePath,
                                ImageValidationResult validation, String sourceUrl, StripText text);

    /**
     * Analyzes image data in memory and creates comprehensive metadata.
     * <p>
     * Convenience overload that delegates to the text-aware version with no text.
     * </p>
     */
    default ImageMetadata analyzeImage(int comicId, String comicName, byte[] imageData, String filePath,
                               ImageValidationResult validation, String sourceUrl) {
        return analyzeImage(comicId, comicName, imageData, filePath, validation, sourceUrl, StripText.NONE);
    }
}
