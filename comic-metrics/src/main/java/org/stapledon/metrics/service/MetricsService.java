package org.stapledon.metrics.service;

import org.springframework.stereotype.Service;
import org.stapledon.common.dto.ImageCacheStats;
import org.stapledon.metrics.collector.StorageMetricsCollector;
import org.stapledon.metrics.dto.AccessMetricsData;
import org.stapledon.metrics.dto.CombinedMetricsData;
import org.stapledon.metrics.repository.AccessMetricsRepository;

import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

/**
 * The entry point for reading and refreshing metrics: delegates to the collectors and repositories behind them.
 */
@Slf4j
@ToString
@Service
@RequiredArgsConstructor
public class MetricsService {

    private final StorageMetricsCollector storageMetricsCollector;
    private final AccessMetricsRepository accessMetricsRepository;
    private final CombinedMetricsService combinedMetricsService;

    /**
     * Get current storage metrics for all comics.
     * These metrics are computed from filesystem scans.
     */
    public ImageCacheStats getStorageMetrics() {
        log.debug("Getting storage metrics");
        return storageMetricsCollector.cacheStats();
    }

    /**
     * Get access metrics for all comics.
     * These metrics track API access patterns and cache hit/miss rates.
     */
    public AccessMetricsData getAccessMetrics() {
        log.debug("Getting access metrics");
        return accessMetricsRepository.get();
    }

    /**
     * Get combined metrics including both storage and access data.
     * Joined on demand from the in-memory storage and access metrics.
     */
    public CombinedMetricsData getCombinedMetrics() {
        log.debug("Computing combined metrics on-demand");
        return combinedMetricsService.buildCombinedMetrics();
    }

    /**
     * Force an immediate refresh of storage metrics.
     * Triggers a filesystem scan to update storage statistics.
     */
    public ImageCacheStats refreshStorageMetrics() {
        log.info("Refreshing storage metrics");
        storageMetricsCollector.updateStats();
        return storageMetricsCollector.cacheStats();
    }

    /**
     * Force an immediate refresh of all metrics.
     * Scans storage and persists the access metrics.
     */
    public void refreshAllMetrics() {
        log.info("Refreshing all metrics");
        combinedMetricsService.forceRefreshAll();
    }
}
