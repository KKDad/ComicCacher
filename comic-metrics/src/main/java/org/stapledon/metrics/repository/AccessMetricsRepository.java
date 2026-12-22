package org.stapledon.metrics.repository;

import org.springframework.beans.factory.annotation.Qualifier;
import org.stapledon.common.util.JsonStateFile;
import org.stapledon.common.util.NfsFileOperations;
import org.stapledon.metrics.dto.AccessMetricsData;

import com.google.gson.Gson;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

/**
 * Repository for access metrics persistence.
 * Loads and saves access metrics to access-metrics.json in the cache directory.
 * Configured as a bean in MetricsConfiguration when metrics are enabled.
 */
@Slf4j
@ToString
public class AccessMetricsRepository {

    private final Gson gson;
    private final JsonStateFile<AccessMetricsData> file;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    private AccessMetricsData cachedMetrics;

    private static final String ACCESS_METRICS_FILE = "access-metrics.json";

    public AccessMetricsRepository(
            @Qualifier("gsonWithLocalDate") Gson gson,
            @Qualifier("cacheLocation") String cacheLocation) {
        this.gson = gson;
        this.file = new JsonStateFile<>(NfsFileOperations.resolvePath(cacheLocation, ACCESS_METRICS_FILE), this::parse);
    }

    /**
     * Initialize by loading existing access metrics.
     */
    @jakarta.annotation.PostConstruct
    public void init() {
        read();
    }

    /**
     * Get the current access metrics: empty ones when none were saved yet, or while the file can't be read.
     */
    public AccessMetricsData get() {
        return read().orElseGet(this::createEmpty);
    }

    /**
     * The current access metrics, from memory once the file has been read. Empty while the file can't be read, so its history is unknown; each call
     * tries it again.
     */
    public Optional<AccessMetricsData> read() {
        lock.readLock().lock();
        try {
            if (cachedMetrics != null) {
                return Optional.of(cachedMetrics);
            }
        } finally {
            lock.readLock().unlock();
        }
        lock.writeLock().lock();
        try {
            if (cachedMetrics == null) {
                cachedMetrics = file.read().orElseGet(this::createEmpty);
                log.info("Loaded access metrics for {} comics from {}", cachedMetrics.getComicMetrics().size(), ACCESS_METRICS_FILE);
            }
            return Optional.of(cachedMetrics);
        } catch (IOException _) {
            return Optional.empty();
        } finally {
            lock.writeLock().unlock();
        }
    }

    private AccessMetricsData parse(String json) {
        return Optional.ofNullable(gson.fromJson(json, AccessMetricsData.class))
                .filter(metrics -> metrics.getComicMetrics() != null)
                .orElse(null);
    }

    /**
     * Save access metrics to the JSON file. Returns false when they weren't saved, which includes a file that can't be read.
     */
    public boolean save(AccessMetricsData metrics) {
        lock.writeLock().lock();
        try {
            // Update timestamp
            metrics.setLastUpdated(OffsetDateTime.now(ZoneOffset.UTC));
            file.write(gson.toJson(metrics));
            cachedMetrics = metrics;
            log.debug("Saved access metrics for {} comics", metrics.getComicMetrics().size());
            return true;
        } catch (IOException e) {
            log.error("Failed to save access metrics to {}", ACCESS_METRICS_FILE, e);
            return false;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Create an empty AccessMetricsData object.
     */
    private AccessMetricsData createEmpty() {
        return AccessMetricsData.builder()
                .lastUpdated(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }
}
