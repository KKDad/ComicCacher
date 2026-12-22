package org.stapledon.common.service;

import org.stapledon.common.dto.DuplicateValidationResult;

import java.time.LocalDate;

/**
 * Service interface for detecting duplicate images before saving to the comic cache.
 * Prevents storing the same comic strip multiple times across different dates within the same year.
 */
public interface DuplicateValidationService {
    /**
     * Validates that an image is not a duplicate of an existing cached image for the same comic and year.
     * Allows re-downloading the same date (which would overwrite the existing file).
     */
    DuplicateValidationResult validateNoDuplicate(int comicId, String comicName, LocalDate date, byte[] imageData);
}
