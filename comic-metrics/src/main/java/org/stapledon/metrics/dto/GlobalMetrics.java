package org.stapledon.metrics.dto;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * Aggregate metrics across all comics in the cache.
 * Provides a high-level overview of the entire comic collection.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
@Builder
@ToString(onlyExplicitlyIncluded = true)
public class GlobalMetrics {

    // Paths of the oldest and newest image
    @ToString.Include
    private String oldestImage;

    @ToString.Include
    private String newestImage;

    private List<String> years;

    @ToString.Include
    @Builder.Default
    private long totalStorageBytes = 0;

    @ToString.Include
    @Builder.Default
    private int totalImageCount = 0;

    private Map<String, Long> storageByYear;

    private Map<String, Integer> imageCountByYear;
}
