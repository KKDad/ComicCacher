package org.stapledon.api.dto.metrics;

import org.stapledon.metrics.dto.YearlyStorageMetrics;

import java.util.Map;

/**
 * Typed wrapper for per-comic storage metric data.
 */
public record ComicStorageMetricView(
        Integer comicId,
        String source,
        String comicName,
        double totalBytes,
        int imageCount,
        Map<String, YearlyStorageMetrics> storageByYear) {
}
