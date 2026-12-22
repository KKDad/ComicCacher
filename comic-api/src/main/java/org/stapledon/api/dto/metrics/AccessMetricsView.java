package org.stapledon.api.dto.metrics;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * The access half of CombinedMetrics, as the source of the GraphQL {@code AccessMetrics} type.
 */
public record AccessMetricsView(
        int totalAccesses,
        List<ComicAccessMetricView> comics,
        OffsetDateTime lastUpdated) {
}
