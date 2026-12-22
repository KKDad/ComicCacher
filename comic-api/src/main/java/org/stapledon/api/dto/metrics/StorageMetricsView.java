package org.stapledon.api.dto.metrics;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * The storage half of CombinedMetrics, as the source of the GraphQL {@code StorageMetrics} type.
 */
public record StorageMetricsView(
        double totalBytes,
        int comicCount,
        List<ComicStorageMetricView> comics,
        OffsetDateTime lastUpdated) {
}
