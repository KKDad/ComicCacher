package org.stapledon.api.dto.health;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * DTO for system resource information.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ToString(onlyExplicitlyIncluded = true)
public class SystemResources {

    @ToString.Include private int availableProcessors;

    // In MB
    @ToString.Include private MemoryInfo memory;

    /**
     * Memory metrics.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @ToString(onlyExplicitlyIncluded = true)
    public static class MemoryInfo {
        @ToString.Include private long totalMemory;

        @ToString.Include private long freeMemory;

        private long maxMemory;

        @ToString.Include private double usedPercentage;
    }
}
