package org.stapledon.metrics.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.stapledon.metrics.collector.AccessMetricsCollector;
import org.stapledon.metrics.collector.StorageMetricsCollector;
import org.stapledon.metrics.repository.AccessMetricsRepository;
import org.stapledon.metrics.repository.MetricsArchiver;

import com.google.gson.Gson;
import java.time.Clock;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

/**
 * Creates the metrics collectors and repositories.
 */
@Slf4j
@ToString
@Configuration(proxyBeanMethods = false)
public class MetricsConfiguration {

    /**
     * Scans the filesystem for storage statistics.
     */
    @Bean
    public StorageMetricsCollector storageMetricsCollector(@Qualifier("cacheLocation") String cacheLocation) {
        log.debug("Creating StorageMetricsCollector");
        return new StorageMetricsCollector(cacheLocation);
    }

    /**
     * Counts comic accesses and cache hits and misses, and saves them after every {@code persist-threshold} accesses.
     */
    @Bean
    public AccessMetricsCollector accessMetricsCollector(AccessMetricsRepository accessMetricsRepository,
            @org.springframework.beans.factory.annotation.Value("${comics.metrics.persist-threshold:50}") int persistThreshold) {
        log.debug("Creating AccessMetricsCollector with persist threshold: {}", persistThreshold);
        return new AccessMetricsCollector(accessMetricsRepository, persistThreshold);
    }

    /**
     * Keeps the access metrics in a JSON file.
     */
    @Bean
    public AccessMetricsRepository accessMetricsRepository(@Qualifier("gsonWithLocalDate") Gson gson,
            @Qualifier("cacheLocation") String cacheLocation) {
        log.debug("Creating AccessMetricsRepository");
        return new AccessMetricsRepository(gson, cacheLocation);
    }

    /**
     * Keeps the daily metrics snapshots.
     */
    @Bean
    public MetricsArchiver metricsArchiver(@Qualifier("gsonWithLocalDate") Gson gson,
            @Qualifier("cacheLocation") String cacheLocation, Clock clock) {
        log.debug("Creating MetricsArchiver");
        return new MetricsArchiver(gson, cacheLocation, clock);
    }
}
