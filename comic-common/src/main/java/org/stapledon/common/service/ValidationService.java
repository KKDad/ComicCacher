package org.stapledon.common.service;

import org.stapledon.common.dto.ImageValidationResult;

/**
 * Service interface for validating image data integrity and format.
 * Provides validation for comic strips and avatars to ensure only well-formed
 * images are saved to the cache.
 */
public interface ValidationService {
    /**
     * Validates image data to ensure it is a well-formed image.
     * Checks for null/empty data, readable format, valid dimensions, and size limits.
     */
    ImageValidationResult validate(byte[] imageData);

    /**
     * Validates image data and additionally checks that dimensions meet minimum requirements.
     * Useful for ensuring comic strips are large enough to be readable.
     */
    ImageValidationResult validateWithMinDimensions(byte[] imageData, int minWidth, int minHeight);

}
