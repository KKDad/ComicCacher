package org.stapledon.engine.batch.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Optional;

import org.stapledon.common.config.CacheProperties;

@DisplayName("BatchJobLogService")
class BatchJobLogServiceTest {

    @TempDir
    Path tempDir;

    private BatchJobLogService service;

    @BeforeEach
    void setUp() {
        CacheProperties cacheProperties = CacheProperties.builder()
                .location(tempDir.toString())
                .build();
        service = new BatchJobLogService(cacheProperties, Clock.systemDefaultZone());
    }

    @Test
    @DisplayName("should read existing log file by name")
    void shouldReadExistingLogFile() throws Exception {
        Path logDir = tempDir.resolve("batch-logs").resolve("TestJob");
        Files.createDirectories(logDir);
        Files.writeString(logDir.resolve("TestJob-20260320-a3f7b2c1.log"), "INFO Starting job...\nINFO Job completed.");

        Optional<String> log = service.getExecutionLog("TestJob", "TestJob-20260320-a3f7b2c1.log");
        assertThat(log).isPresent();
        assertThat(log.get()).contains("Starting job");
        assertThat(log.get()).contains("Job completed");
    }

    @Test
    @DisplayName("should return empty for missing log file")
    void shouldReturnEmptyForMissingLog() {
        Optional<String> log = service.getExecutionLog("NonexistentJob", "NonexistentJob-20260320-abcd1234.log");
        assertThat(log).isEmpty();
    }

    @Test
    @DisplayName("should return empty string for empty log file")
    void shouldReturnEmptyStringForEmptyLogFile() throws Exception {
        Path logDir = tempDir.resolve("batch-logs").resolve("TestJob");
        Files.createDirectories(logDir);
        Files.writeString(logDir.resolve("TestJob-20260320-abcd1234.log"), "");

        Optional<String> log = service.getExecutionLog("TestJob", "TestJob-20260320-abcd1234.log");
        assertThat(log).isPresent();
        assertThat(log.get()).isEmpty();
    }
}
