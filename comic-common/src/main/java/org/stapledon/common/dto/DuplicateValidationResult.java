package org.stapledon.common.dto;

import java.time.LocalDate;

import lombok.Builder;
import lombok.Data;
import lombok.ToString;

/**
 * Data Transfer Object representing the result of a duplicate image validation check.
 * Indicates whether an image is a duplicate of an existing cached image.
 */
@Data
@Builder
@ToString(onlyExplicitlyIncluded = true)
public class DuplicateValidationResult {
    @ToString.Include
    private final boolean duplicate;

    @ToString.Include
    private final LocalDate duplicateDate;

    private final String duplicateFilePath;

    @ToString.Include
    private final String hash;

    /**
     * Factory method to create a result indicating the image is unique (not a duplicate).
     */
    public static DuplicateValidationResult unique(String hash) {
        return DuplicateValidationResult.builder()
                .duplicate(false)
                .hash(hash)
                .build();
    }

    /**
     * Factory method to create a result indicating the image is a duplicate.
     */
    public static DuplicateValidationResult duplicate(String hash, LocalDate duplicateDate, String duplicateFilePath) {
        return DuplicateValidationResult.builder()
                .duplicate(true)
                .hash(hash)
                .duplicateDate(duplicateDate)
                .duplicateFilePath(duplicateFilePath)
                .build();
    }
}
