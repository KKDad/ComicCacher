package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.batch.dto.BatchExecutionSummary;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

class JsonBatchExecutionTrackerTest {

    @TempDir
    Path tempDir;

    private JsonBatchExecutionTracker tracker;
    private CacheProperties cacheProperties;
    private Gson gson;

    private static final ZoneId TORONTO = ZoneId.of("America/Toronto");

    @BeforeEach
    void setUp() {
        cacheProperties = mock(CacheProperties.class);
        when(cacheProperties.getLocation()).thenReturn(tempDir.toString());

        gson = GsonUtils.createGson();

        tracker = trackerWith(Clock.system(TORONTO));
    }

    @Test
    void afterJobPersistsExecutionToJson() {
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.COMPLETED);

        tracker.afterJob(execution);

        Optional<BatchExecutionSummary> result = tracker.getLastExecution("TestJob");
        assertThat(result).isPresent();
        assertThat(result.get().getJobName()).isEqualTo("TestJob");
        assertThat(result.get().getStatus()).isEqualTo("COMPLETED");
        assertThat(result.get().getExecutionId()).isEqualTo(1L);
    }

    @Test
    void afterJobPrependsNewExecutionsToHistory() {
        tracker.afterJob(createJobExecution("TestJob", 1L, BatchStatus.COMPLETED));
        tracker.afterJob(createJobExecution("TestJob", 2L, BatchStatus.FAILED));
        tracker.afterJob(createJobExecution("TestJob", 3L, BatchStatus.COMPLETED));

        List<BatchExecutionSummary> history = tracker.getExecutionHistory("TestJob", 10);
        assertThat(history).hasSize(3);
        assertThat(history.get(0).getExecutionId()).isEqualTo(3L);
        assertThat(history.get(1).getExecutionId()).isEqualTo(2L);
        assertThat(history.get(2).getExecutionId()).isEqualTo(1L);
    }

    @Test
    void afterJobTrimsHistoryToCap() {
        for (long i = 1; i <= 8; i++) {
            tracker.afterJob(createJobExecution("TestJob", i, BatchStatus.COMPLETED));
        }

        List<BatchExecutionSummary> history = tracker.getExecutionHistory("TestJob", 10);
        assertThat(history).hasSize(5);
        assertThat(history.get(0).getExecutionId()).isEqualTo(8L);
        assertThat(history.get(4).getExecutionId()).isEqualTo(4L);
    }

    @Test
    void afterJobKeepsHistoryByAgeAndAlwaysTheNewestRun() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-02T16:00:00Z"), TORONTO);
        JsonBatchExecutionTracker dated = new JsonBatchExecutionTracker(cacheProperties, gson, 30, 500, "America/Toronto", clock, Set::of);
        dated.afterJob(createJobExecutionWithTimes("DailyJob", 1L, LocalDateTime.of(2026, 8, 1, 10, 0), LocalDateTime.of(2026, 8, 1, 10, 5)));
        dated.afterJob(createJobExecutionWithTimes("RareJob", 2L, LocalDateTime.of(2026, 8, 2, 10, 0), LocalDateTime.of(2026, 8, 2, 10, 5)));
        dated.afterJob(createJobExecutionWithTimes("DailyJob", 3L, LocalDateTime.of(2026, 9, 20, 10, 0), LocalDateTime.of(2026, 9, 20, 10, 5)));
        dated.afterJob(createJobExecutionWithTimes("DailyJob", 4L, LocalDateTime.of(2026, 10, 2, 10, 0), LocalDateTime.of(2026, 10, 2, 10, 5)));

        assertThat(dated.getExecutionHistory("DailyJob", 10)).extracting(BatchExecutionSummary::getExecutionId).containsExactly(4L, 3L);
        // Older than 30 days, but it's the job's last run
        assertThat(dated.getExecutionHistory("RareJob", 10)).extracting(BatchExecutionSummary::getExecutionId).containsExactly(2L);
    }

    @Test
    void afterJobDropsHistoryOfJobsThatNoLongerExist() throws Exception {
        Files.writeString(tempDir.resolve("batch-executions.json"), """
                {"MetricsUpdateJob": [{"jobName": "MetricsUpdateJob", "status": "COMPLETED",
                  "startTime": "2026-01-09T16:38:16Z", "endTime": "2026-01-09T16:38:17Z"}]}
                """);
        JsonBatchExecutionTracker known = new JsonBatchExecutionTracker(cacheProperties, gson, 30, 500, "America/Toronto",
                Clock.system(TORONTO), () -> Set.of("TestJob"));

        known.afterJob(createJobExecution("TestJob", 1L, BatchStatus.COMPLETED));

        assertThat(known.getExecutionHistory("MetricsUpdateJob", 10)).isEmpty();
        assertThat(known.getExecutionHistory("TestJob", 10)).hasSize(1);
    }

    @Test
    void afterJobKeepsHistoryOfJobsSwitchedOffInConfiguration() throws Exception {
        Files.writeString(tempDir.resolve("batch-executions.json"), """
                {"ComicBackfillJob": [{"jobName": "ComicBackfillJob", "status": "COMPLETED",
                  "startTime": "2026-01-09T16:38:16Z", "endTime": "2026-01-09T16:38:17Z"}]}
                """);
        Job onlyEnabledJob = mock(Job.class);
        when(onlyEnabledJob.getName()).thenReturn("ComicDownloadJob");

        new ApplicationContextRunner()
                .withBean(CacheProperties.class, () -> cacheProperties)
                .withBean("gsonWithLocalDate", Gson.class, () -> gson)
                .withBean(Clock.class, () -> Clock.system(TORONTO))
                .withBean(Job.class, () -> onlyEnabledJob)
                .withBean(JsonBatchExecutionTracker.class)
                .run(context -> context.getBean(JsonBatchExecutionTracker.class).afterJob(createJobExecution("ComicDownloadJob", 1L, BatchStatus.COMPLETED)));

        assertThat(tracker.getExecutionHistory("ComicBackfillJob", 10)).hasSize(1);
        assertThat(tracker.getExecutionHistory("ComicDownloadJob", 10)).hasSize(1);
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

        BatchExecutionSummary summary = tracker.getLastExecution("TestJob").orElseThrow();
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

        BatchExecutionSummary summary = tracker.getLastExecution("TestJob").orElseThrow();
        assertThat(summary.getParameters()).containsEntry("targetDate", "2026-03-17");
    }

    @Test
    void afterJobCapturesErrorMessageOnFailure() {
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.FAILED);
        execution.addFailureException(new RuntimeException("Download timeout"));

        tracker.afterJob(execution);

        BatchExecutionSummary summary = tracker.getLastExecution("TestJob").orElseThrow();
        assertThat(summary.getErrorMessage()).isEqualTo("Download timeout");
    }

    @Test
    void getLastExecutionReturnsEmptyWhenNoHistory() {
        assertThat(tracker.getLastExecution("NonExistentJob")).isEmpty();
    }

    @Test
    void getExecutionHistoryReturnsEmptyListForUnknownJob() {
        assertThat(tracker.getExecutionHistory("NonExistentJob", 10)).isEmpty();
    }

    @Test
    void getExecutionHistoryRespectsCountLimit() {
        for (long i = 1; i <= 5; i++) {
            tracker.afterJob(createJobExecution("TestJob", i, BatchStatus.COMPLETED));
        }

        assertThat(tracker.getExecutionHistory("TestJob", 3)).hasSize(3);
    }

    @Test
    void getExecutionHistoryForDateRangeFiltersCorrectly() {
        tracker.afterJob(createJobExecutionWithTimes("TestJob", 1L,
                LocalDateTime.of(2026, 3, 15, 6, 0), LocalDateTime.of(2026, 3, 15, 6, 30)));
        tracker.afterJob(createJobExecutionWithTimes("TestJob", 2L,
                LocalDateTime.of(2026, 3, 16, 6, 0), LocalDateTime.of(2026, 3, 16, 6, 30)));
        tracker.afterJob(createJobExecutionWithTimes("TestJob", 3L,
                LocalDateTime.of(2026, 3, 17, 6, 0), LocalDateTime.of(2026, 3, 17, 6, 30)));

        List<BatchExecutionSummary> result = tracker.getExecutionHistoryForDateRange(
                "TestJob", LocalDate.of(2026, 3, 16), LocalDate.of(2026, 3, 17));
        assertThat(result).hasSize(2);
    }

    @Test
    void getExecutionFindsById() {
        tracker.afterJob(createJobExecution("JobA", 1L, BatchStatus.COMPLETED));
        tracker.afterJob(createJobExecution("JobB", 2L, BatchStatus.FAILED));

        Optional<BatchExecutionSummary> result = tracker.getExecution(2L);
        assertThat(result).isPresent();
        assertThat(result.get().getJobName()).isEqualTo("JobB");
    }

    @Test
    void getExecutionReturnsEmptyForUnknownId() {
        tracker.afterJob(createJobExecution("TestJob", 1L, BatchStatus.COMPLETED));
        assertThat(tracker.getExecution(999L)).isEmpty();
    }

    @Test
    void hasJobRunTodayReturnsTrueWhenJobRanToday() {
        JobExecution execution = createJobExecutionWithTimes("TestJob", 1L,
                LocalDateTime.now().minusHours(1), LocalDateTime.now());

        tracker.afterJob(execution);

        assertThat(tracker.hasJobRunToday("TestJob")).isTrue();
    }

    @Test
    void hasJobRunTodayReturnsFalseWhenJobRanYesterday() {
        JobExecution execution = createJobExecutionWithTimes("TestJob", 1L,
                LocalDateTime.now().minusDays(1), LocalDateTime.now().minusDays(1).plusMinutes(30));

        tracker.afterJob(execution);

        assertThat(tracker.hasJobRunToday("TestJob")).isFalse();
    }

    @Test
    void afterJobStoresTheInstantSpringBatchRecordedInTheJvmZone() {
        // Spring Batch stamps LocalDateTime.now() in the JVM's zone (UTC in the containers, and in these tests)
        LocalDateTime recordedStart = LocalDateTime.of(2026, 9, 29, 1, 0);
        tracker.afterJob(createJobExecutionWithTimes("TestJob", 1L, recordedStart, recordedStart.plusMinutes(30)));

        OffsetDateTime stored = tracker.getLastExecution("TestJob").orElseThrow().getStartTime();
        assertThat(stored.toInstant()).isEqualTo(recordedStart.atZone(ZoneId.systemDefault()).toInstant());
        assertThat(stored.getOffset()).isEqualTo(TORONTO.getRules().getOffset(stored.toInstant()));
    }

    @Test
    void getExecutionHistoryForDateRangeUsesTheBatchTimezoneDay() throws Exception {
        // 01:00 UTC on the 29th is 21:00 on the 28th in Toronto
        Files.writeString(tempDir.resolve("batch-executions.json"), """
                {"TestJob": [{"executionId": 1, "jobName": "TestJob", "status": "COMPLETED",
                  "startTime": "2026-09-29T01:00:00Z", "endTime": "2026-09-29T01:30:00Z"}]}
                """);

        assertThat(tracker.getExecutionHistoryForDateRange("TestJob", LocalDate.of(2026, 9, 28), LocalDate.of(2026, 9, 28))).hasSize(1);
        assertThat(tracker.getExecutionHistoryForDateRange("TestJob", LocalDate.of(2026, 9, 29), LocalDate.of(2026, 9, 29))).isEmpty();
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
            String started = tracker.getLastExecution("TestJob").orElseThrow().getLogFileName();
            assertThat(started).isEqualTo(MDC.get("batchLogPath").substring("TestJob/".length()) + ".log");

            if (logPathLost) {
                MDC.remove("batchLogPath");
            }
            execution.setStatus(BatchStatus.COMPLETED);
            execution.setEndTime(LocalDateTime.now());
            tracker.afterJob(execution);

            assertThat(tracker.getExecutionHistory("TestJob", 10)).singleElement()
                    .extracting(BatchExecutionSummary::getStatus, BatchExecutionSummary::getLogFileName)
                    .containsExactly("COMPLETED", started);
        } finally {
            MDC.clear();
        }
    }

    @Test
    void hasJobRunTodayUsesBatchTimezoneForToday() {
        // 21:00 in Toronto on 2026-09-27 is already 2026-09-28 in UTC
        Clock clock = Clock.fixed(Instant.parse("2026-09-28T01:00:00Z"), ZoneOffset.UTC);
        JsonBatchExecutionTracker torontoTracker = trackerWith(clock);
        torontoTracker.afterJob(createJobExecutionWithTimes("TestJob", 1L,
                LocalDateTime.of(2026, 9, 27, 7, 30), LocalDateTime.of(2026, 9, 27, 7, 45)));

        assertThat(torontoTracker.hasJobRunToday("TestJob")).isTrue();
    }

    @Test
    void hasJobRunTodayReturnsFalseAfterMidnightInBatchTimezone() {
        // 01:00 in Toronto on 2026-09-28; the job ended late on the 27th
        Clock clock = Clock.fixed(Instant.parse("2026-09-28T05:00:00Z"), ZoneOffset.UTC);
        JsonBatchExecutionTracker torontoTracker = trackerWith(clock);
        torontoTracker.afterJob(createJobExecutionWithTimes("TestJob", 1L,
                LocalDateTime.of(2026, 9, 27, 22, 0), LocalDateTime.of(2026, 9, 27, 22, 30)));

        assertThat(torontoTracker.hasJobRunToday("TestJob")).isFalse();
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

        BatchExecutionSummary summary = tracker.getLastExecution("TestJob").orElseThrow();
        assertThat(summary.getStatus()).isEqualTo(expectedStatus);
    }

    @Test
    void parseWithMigrationHandlesLegacySingleEntryFormat() {
        String legacyJson = """
                {
                  "ComicDownloadJob": {
                    "executionId": 42,
                    "status": "COMPLETED",
                    "startTime": "2026-03-16T06:00:00",
                    "endTime": "2026-03-16T06:30:00",
                    "exitCode": "COMPLETED"
                  }
                }
                """;

        Map<String, List<BatchExecutionSummary>> result = tracker.parseWithMigration(legacyJson);
        assertThat(result).containsKey("ComicDownloadJob");
        assertThat(result.get("ComicDownloadJob")).hasSize(1);
        assertThat(result.get("ComicDownloadJob").getFirst().getStatus()).isEqualTo("COMPLETED");
        assertThat(result.get("ComicDownloadJob").getFirst().getJobName()).isEqualTo("ComicDownloadJob");
    }

    @Test
    void parseWithMigrationHandlesNewListFormat() {
        String newJson = """
                {
                  "ComicDownloadJob": [
                    {
                      "executionId": 2,
                      "jobName": "ComicDownloadJob",
                      "status": "COMPLETED",
                      "startTime": "2026-03-17T06:00:00",
                      "endTime": "2026-03-17T06:30:00"
                    },
                    {
                      "executionId": 1,
                      "jobName": "ComicDownloadJob",
                      "status": "FAILED",
                      "startTime": "2026-03-16T06:00:00",
                      "endTime": "2026-03-16T06:30:00"
                    }
                  ]
                }
                """;

        Map<String, List<BatchExecutionSummary>> result = tracker.parseWithMigration(newJson);
        assertThat(result.get("ComicDownloadJob")).hasSize(2);
        assertThat(result.get("ComicDownloadJob").get(0).getExecutionId()).isEqualTo(2L);
    }

    @Test
    void parseWithMigrationTellsAnEmptyHistoryFromNoDocument() {
        assertThat(tracker.parseWithMigration("{}")).isEmpty();
        assertThat(tracker.parseWithMigration("")).isNull();
        assertThatThrownBy(() -> tracker.parseWithMigration("null")).isInstanceOf(JsonParseException.class);
    }

    @Test
    void multipleJobsStoredIndependently() {
        tracker.afterJob(createJobExecution("JobA", 1L, BatchStatus.COMPLETED));
        tracker.afterJob(createJobExecution("JobB", 2L, BatchStatus.FAILED));
        tracker.afterJob(createJobExecution("JobA", 3L, BatchStatus.COMPLETED));

        assertThat(tracker.getExecutionHistory("JobA", 10)).hasSize(2);
        assertThat(tracker.getExecutionHistory("JobB", 10)).hasSize(1);
    }

    @Test
    void atomicWriteCreatesFileOnFirstExecution() {
        tracker.afterJob(createJobExecution("TestJob", 1L, BatchStatus.COMPLETED));

        Path jsonFile = tempDir.resolve("batch-executions.json");
        assertThat(Files.exists(jsonFile)).isTrue();
    }

    // =========================================================================
    // beforeJob / Stable ID Tests
    // =========================================================================

    @Test
    void beforeJobWritesStartedEntryToJson() {
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.STARTED);

        tracker.beforeJob(execution);

        Optional<BatchExecutionSummary> result = tracker.getLastExecution("TestJob");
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

        List<BatchExecutionSummary> history = tracker.getExecutionHistory("TestJob", 10);
        assertThat(history).hasSize(1);
        assertThat(history.getFirst().getStatus()).isEqualTo("COMPLETED");
        assertThat(history.getFirst().getExecutionId()).isEqualTo(1L);
        assertThat(history.getFirst().getEndTime()).isNotNull();
    }

    @Test
    void stableIdIncrementsPersistentlyAcrossTrackerInstances() {
        tracker.afterJob(createJobExecution("TestJob", 1L, BatchStatus.COMPLETED));
        assertThat(tracker.getLastExecution("TestJob").orElseThrow().getExecutionId()).isEqualTo(1L);

        // Simulate restart: new tracker instance, same JSON file
        var tracker2 = trackerWith(Clock.system(TORONTO));
        // H2 would restart from 1, but stable ID should continue from 2
        tracker2.afterJob(createJobExecution("TestJob", 1L, BatchStatus.COMPLETED));

        List<BatchExecutionSummary> history = tracker2.getExecutionHistory("TestJob", 10);
        assertThat(history).hasSize(2);
        assertThat(history.get(0).getExecutionId()).isEqualTo(2L);
        assertThat(history.get(1).getExecutionId()).isEqualTo(1L);
    }

    @Test
    void theIdGivenToATriggerIsTheOneTheRunIsStoredUnder() {
        tracker.afterJob(createJobExecution("Earlier", 1L, BatchStatus.COMPLETED));
        tracker.afterJob(createJobExecution("Earlier", 2L, BatchStatus.COMPLETED));
        // After a restart Spring Batch counts from 1 again
        JsonBatchExecutionTracker restarted = trackerWith(Clock.system(TORONTO));

        // Asked for before the run starts; another job starts in between
        long triggered = restarted.stableExecutionId(1L);
        restarted.afterJob(createJobExecution("Other", 2L, BatchStatus.COMPLETED));
        assertThat(restarted.getExecution(triggered)).isEmpty();
        assertThat(restarted.findSpringBatchId(triggered)).contains(1L);
        try {
            restarted.beforeJob(createJobExecution("Triggered", 1L, BatchStatus.STARTED));
            restarted.afterJob(createJobExecution("Triggered", 1L, BatchStatus.COMPLETED));
        } finally {
            MDC.clear();
        }

        assertThat(triggered).isEqualTo(3L);
        assertThat(restarted.getExecution(triggered).orElseThrow().getJobName()).isEqualTo("Triggered");
        assertThat(restarted.getLastExecution("Other").orElseThrow().getExecutionId()).isEqualTo(4L);
        // A short run may be over before the trigger asks
        assertThat(restarted.stableExecutionId(1L)).isEqualTo(triggered);
        // Ran before the restart, so only the history has it
        assertThat(restarted.findSpringBatchId(2L)).isEmpty();
        assertThat(restarted.getExecution(2L).orElseThrow().getJobName()).isEqualTo("Earlier");
    }

    @Test
    void concurrentJobsGetDistinctStableIds() {
        JobExecution execA = createJobExecution("JobA", 1L, BatchStatus.STARTED);
        JobExecution execB = createJobExecution("JobB", 2L, BatchStatus.STARTED);

        tracker.beforeJob(execA);
        tracker.beforeJob(execB);

        Optional<BatchExecutionSummary> a = tracker.getLastExecution("JobA");
        Optional<BatchExecutionSummary> b = tracker.getLastExecution("JobB");
        assertThat(a).isPresent();
        assertThat(b).isPresent();
        assertThat(a.get().getExecutionId()).isNotEqualTo(b.get().getExecutionId());
    }

    @Test
    void afterJobWithoutBeforeJobFallsBackToPrepend() {
        // Skip beforeJob entirely — simulates backward compat
        tracker.afterJob(createJobExecution("TestJob", 1L, BatchStatus.COMPLETED));

        Optional<BatchExecutionSummary> result = tracker.getLastExecution("TestJob");
        assertThat(result).isPresent();
        assertThat(result.get().getStatus()).isEqualTo("COMPLETED");
        assertThat(result.get().getExecutionId()).isNotNull();
    }

    @Test
    void crashedJobLeavesStartedEntry() {
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.STARTED);
        tracker.beforeJob(execution);
        // No afterJob() — simulates a crash

        Optional<BatchExecutionSummary> result = tracker.getLastExecution("TestJob");
        assertThat(result).isPresent();
        assertThat(result.get().getStatus()).isEqualTo("STARTED");
        assertThat(result.get().getEndTime()).isNull();
    }

    @Test
    void executionsDuringAnOutageAreAddedToTheFileAfterwards() throws Exception {
        Path file = tempDir.resolve("batch-executions.json");
        runJob("TestJob", 1L);
        runJob("OtherJob", 2L);
        JobExecution running = createJobExecution("TestJob", 3L, BatchStatus.COMPLETED);
        tracker.beforeJob(running);
        String before = Files.readString(file);

        setReadable(file, false);
        tracker.afterJob(running);
        runJob("TestJob", 4L);
        assertThat(tracker.getExecutionHistory("TestJob", 10)).extracting(BatchExecutionSummary::getStatus)
                .containsExactly("COMPLETED", "COMPLETED", "COMPLETED");
        assertThat(tracker.getLastExecution("OtherJob")).as("last known content").isPresent();

        setReadable(file, true);
        assertThat(Files.readString(file)).isEqualTo(before);
        runJob("OtherJob", 5L);

        JsonBatchExecutionTracker reloaded = trackerWith(Clock.system(TORONTO));
        assertThat(reloaded.getExecutionHistory("TestJob", 10)).extracting(BatchExecutionSummary::getExecutionId).containsExactly(4L, 3L, 1L);
        assertThat(reloaded.getExecutionHistory("TestJob", 10)).extracting(BatchExecutionSummary::getStatus).containsOnly("COMPLETED");
        assertThat(reloaded.getExecutionHistory("OtherJob", 10)).extracting(BatchExecutionSummary::getExecutionId).containsExactly(5L, 2L);
    }

    @Test
    void aJobStartedAfterARestartDuringAnOutageGetsAFreeIdOnceTheFileIsRead() throws Exception {
        Path file = tempDir.resolve("batch-executions.json");
        runJob("TestJob", 1L);
        setReadable(file, false);
        JsonBatchExecutionTracker restarted = trackerWith(Clock.system(TORONTO));
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.FAILED);
        restarted.beforeJob(execution);

        setReadable(file, true);
        restarted.afterJob(execution);

        assertThat(trackerWith(Clock.system(TORONTO)).getExecutionHistory("TestJob", 10))
                .extracting(BatchExecutionSummary::getExecutionId, BatchExecutionSummary::getStatus)
                .containsExactly(tuple(2L, "FAILED"), tuple(1L, "COMPLETED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{not json", "", "null", "[]"})
    void aCorruptFileIsKeptAside(String content) throws Exception {
        Files.writeString(tempDir.resolve("batch-executions.json"), content);

        runJob("TestJob", 1L);

        assertThat(tracker.getExecutionHistory("TestJob", 10)).hasSize(1);
        try (Stream<Path> files = Files.list(tempDir)) {
            assertThat(files.filter(file -> file.getFileName().toString().startsWith("batch-executions.json.corrupt-"))).singleElement()
                    .satisfies(aside -> assertThat(Files.readString(aside)).isEqualTo(content));
        }
    }

    private void runJob(String jobName, long h2Id) {
        JobExecution execution = createJobExecution(jobName, h2Id, BatchStatus.COMPLETED);
        tracker.beforeJob(execution);
        tracker.afterJob(execution);
    }

    @Test
    void anIdGivenToATriggerDuringAnOutageNeverReplacesTheRunThatHasIt() throws Exception {
        Path file = tempDir.resolve("batch-executions.json");
        runJob("TestJob", 1L);
        setReadable(file, false);
        JsonBatchExecutionTracker restarted = trackerWith(Clock.system(TORONTO));
        JobExecution execution = createJobExecution("TestJob", 1L, BatchStatus.FAILED);
        execution.setStartTime(execution.getStartTime().plusHours(1));
        // Nothing has been read since the restart, so this is an id the file already holds
        assertThat(restarted.stableExecutionId(1L)).isEqualTo(1L);
        restarted.beforeJob(execution);

        setReadable(file, true);
        restarted.afterJob(execution);

        assertThat(trackerWith(Clock.system(TORONTO)).getExecutionHistory("TestJob", 10))
                .extracting(BatchExecutionSummary::getExecutionId, BatchExecutionSummary::getStatus)
                .containsExactly(tuple(2L, "FAILED"), tuple(1L, "COMPLETED"));
    }

    private static void setReadable(Path file, boolean readable) throws IOException {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(readable ? "rw-------" : "---------"));
    }

    // =========================================================================
    // Test Helpers
    // =========================================================================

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

    /** A Toronto tracker that keeps everything for 100 years, capped at 5 runs per job, and knows no job names (prunes none). */
    private JsonBatchExecutionTracker trackerWith(Clock clock) {
        return new JsonBatchExecutionTracker(cacheProperties, gson, 36500, 5, "America/Toronto", clock, Set::of);
    }
}
