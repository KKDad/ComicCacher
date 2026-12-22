package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.batch.dto.BatchExecutionSummary;

class JsonBatchExecutionTrackerTest {

    private static final ZoneId TORONTO = ZoneId.of("America/Toronto");

    @TempDir
    Path tempDir;

    private BatchExecutionHistory history;
    private JsonBatchExecutionTracker tracker;

    @BeforeEach
    void setUp() {
        tracker = trackerWith(Clock.system(TORONTO));
    }

    @Test
    void afterJobCapturesStepDetails() {
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.COMPLETED);
        StepExecution step = new StepExecution("downloadStep", execution);
        step.setStatus(BatchStatus.COMPLETED);
        step.setReadCount(100);
        step.setWriteCount(95);
        step.setFilterCount(5);
        step.setStartTime(LocalDateTime.of(2026, 3, 17, 6, 0, 0));
        step.setEndTime(LocalDateTime.of(2026, 3, 17, 6, 10, 0));
        execution.addStepExecutions(List.of(step));

        tracker.afterJob(execution);

        BatchExecutionSummary summary = history.getLastExecution("TestJob").orElseThrow();
        assertThat(summary.getSteps()).hasSize(1);
        assertThat(summary.getSteps().getFirst().stepName()).isEqualTo("downloadStep");
        assertThat(summary.getSteps().getFirst().readCount()).isEqualTo(100);
        assertThat(summary.getSteps().getFirst().writeCount()).isEqualTo(95);
    }

    @Test
    void afterJobCapturesParameters() {
        JobParameters params = new JobParametersBuilder()
                .addString("targetDate", "2026-03-17")
                .toJobParameters();

        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.COMPLETED, params);

        tracker.afterJob(execution);

        BatchExecutionSummary summary = history.getLastExecution("TestJob").orElseThrow();
        assertThat(summary.getParameters()).containsEntry("targetDate", "2026-03-17");
    }

    @Test
    void afterJobCapturesErrorMessageOnFailure() {
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.FAILED);
        execution.addFailureException(new RuntimeException("Download timeout"));

        tracker.afterJob(execution);

        BatchExecutionSummary summary = history.getLastExecution("TestJob").orElseThrow();
        assertThat(summary.getErrorMessage()).isEqualTo("Download timeout");
    }

    @Test
    void afterJobStoresTheInstantSpringBatchRecordedInTheJvmZone() {
        // Spring Batch stamps LocalDateTime.now() in the JVM's zone (UTC in the containers, and in these tests)
        LocalDateTime recordedStart = LocalDateTime.of(2026, 9, 29, 1, 0);
        tracker.afterJob(createJobExecutionWithTimes("TestJob", 1L, recordedStart, recordedStart.plusMinutes(30)));

        OffsetDateTime stored = history.getLastExecution("TestJob").orElseThrow().getStartTime();
        assertThat(stored.toInstant()).isEqualTo(recordedStart.atZone(ZoneId.systemDefault()).toInstant());
        assertThat(stored.getOffset()).isEqualTo(TORONTO.getRules().getOffset(stored.toInstant()));
    }

    @Test
    void beforeJobNamesTheLogFileWithTheBatchTimezoneDate() {
        // 22:00 in Toronto on the 28th, 02:00 UTC on the 29th
        Clock clock = Clock.fixed(Instant.parse("2026-09-29T02:00:00Z"), TORONTO);
        JsonBatchExecutionTracker torontoTracker = trackerWith(clock);
        try {
            torontoTracker.beforeJob(createJobExecution("TestJob", 1L, BatchStatus.STARTED));

            assertThat(MDC.get("batchLogPath")).startsWith("TestJob/TestJob-20260928-");
        } finally {
            MDC.clear();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theLogFileNameIsStoredAtStartAndKeptAtTheEnd(boolean logPathLost) {
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.STARTED);
        try {
            tracker.beforeJob(execution);
            String started = history.getLastExecution("TestJob").orElseThrow().getLogFileName();
            assertThat(started).isEqualTo(MDC.get("batchLogPath").substring("TestJob/".length()) + ".log");

            if (logPathLost) {
                MDC.remove("batchLogPath");
            }
            execution.setStatus(BatchStatus.COMPLETED);
            execution.setEndTime(LocalDateTime.now());
            tracker.afterJob(execution);

            assertThat(history.getExecutionHistory("TestJob", 10)).singleElement()
                    .extracting(BatchExecutionSummary::getStatus, BatchExecutionSummary::getLogFileName)
                    .containsExactly("COMPLETED", started);
        } finally {
            MDC.clear();
        }
    }

    @ParameterizedTest
    @CsvSource({
        "COMPLETED, COMPLETED",
        "FAILED, FAILED",
        "STARTED, STARTED"
    })
    void afterJobCapturesCorrectStatus(String batchStatusName, String expectedStatus) {
        BatchStatus batchStatus = BatchStatus.valueOf(batchStatusName);
        tracker.afterJob(createJobExecution("TestJob", 1L, batchStatus));

        BatchExecutionSummary summary = history.getLastExecution("TestJob").orElseThrow();
        assertThat(summary.getStatus()).isEqualTo(expectedStatus);
    }

    @Test
    void beforeJobWritesStartedEntryToJson() {
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.STARTED);

        tracker.beforeJob(execution);

        Optional<BatchExecutionSummary> result = history.getLastExecution("TestJob");
        assertThat(result).isPresent();
        assertThat(result.get().getStatus()).isEqualTo("STARTED");
        assertThat(result.get().getExecutionId()).isEqualTo(1L);
        assertThat(result.get().getStartTime()).isNotNull();
        assertThat(result.get().getEndTime()).isNull();
    }

    @Test
    void afterJobUpdatesStartedEntryInPlace() {
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.STARTED);
        tracker.beforeJob(execution);

        // Simulate job completion
        execution.setStatus(BatchStatus.COMPLETED);
        execution.setExitStatus(new ExitStatus("COMPLETED"));
        execution.setEndTime(LocalDateTime.of(2026, 3, 17, 6, 30, 0));
        tracker.afterJob(execution);

        List<BatchExecutionSummary> executions = history.getExecutionHistory("TestJob", 10);
        assertThat(executions).hasSize(1);
        assertThat(executions.getFirst().getStatus()).isEqualTo("COMPLETED");
        assertThat(executions.getFirst().getExecutionId()).isEqualTo(1L);
        assertThat(executions.getFirst().getEndTime()).isNotNull();
    }

    private JobExecution createJobExecution(String jobName, long executionId, BatchStatus status) {
        return createJobExecution(jobName, executionId, status, new JobParameters());
    }

    private JobExecution createJobExecution(String jobName, long executionId, BatchStatus status, JobParameters params) {
        JobInstance jobInstance = new JobInstance(executionId, jobName);
        JobExecution execution = new JobExecution(executionId, jobInstance, params);
        execution.setStatus(status);
        execution.setExitStatus(new ExitStatus(status.name()));
        execution.setStartTime(LocalDateTime.of(2026, 3, 17, 6, 0, 0));
        execution.setEndTime(LocalDateTime.of(2026, 3, 17, 6, 30, 0));
        return execution;
    }

    private JobExecution createJobExecutionWithTimes(String jobName, long executionId,
                                                     LocalDateTime startTime, LocalDateTime endTime) {
        JobInstance jobInstance = new JobInstance(executionId, jobName);
        JobExecution execution = new JobExecution(executionId, jobInstance, new JobParameters());
        execution.setStatus(BatchStatus.COMPLETED);
        execution.setExitStatus(ExitStatus.COMPLETED);
        execution.setStartTime(startTime);
        execution.setEndTime(endTime);
        return execution;
    }

    private JsonBatchExecutionTracker trackerWith(Clock clock) {
        CacheProperties cacheProperties = CacheProperties.builder().location(tempDir.toString()).build();
        history = new BatchExecutionHistory(cacheProperties, GsonUtils.createGson(), 36500, 5, "America/Toronto", clock, Set::of);
        return new JsonBatchExecutionTracker(history, clock);
    }
}
