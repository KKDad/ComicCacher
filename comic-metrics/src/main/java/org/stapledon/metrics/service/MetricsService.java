package org.stapledon.metrics.service;

import org.stapledon.common.dto.ImageCacheStats;
import org.stapledon.metrics.dto.AccessMetricsData;
import org.stapledon.metrics.dto.CombinedMetricsData;

/**
 * Facade interface for all metrics operations.
 * Provides a single entry point for accessing and managing metrics,
 * abstracting the underlying collectors, repositories, and services.
 *
 * This interface allows for easy conditional behavior when metrics are disabled.
 */
public interface MetricsService {

    /**
     * Get current storage metrics for all comics.
     * These metrics are computed from filesystem scans.
     */
    ImageCacheStats getStorageMetrics();

    /**
     * Get access metrics for all comics.
     * These metrics track API access patterns and cache hit/miss rates.
     */
    AccessMetricsData getAccessMetrics();

    /**
     * Get combined metrics including both storage and access data.
     * Joined on demand from the in-memory storage and access metrics.
     */
    CombinedMetricsData getCombinedMetrics();

    /**
     * Force an immediate refresh of storage metrics.
     * Triggers a filesystem scan to update storage statistics.
     */
    ImageCacheStats refreshStorageMetrics();

    /**
     * Force an immediate refresh of all metrics.
     * Scans storage and persists the access metrics.
     */
    void refreshAllMetrics();
}
