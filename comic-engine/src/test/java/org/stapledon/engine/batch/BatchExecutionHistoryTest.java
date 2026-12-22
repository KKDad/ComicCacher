package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.util.DateTimeUtils;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.batch.dto.BatchExecutionSummary;

class BatchExecutionHistoryTest {

    private static final ZoneId TORONTO = ZoneId.of("America/Toronto");

    @TempDir
    Path tempDir;

    private final Gson gson = GsonUtils.createGson();
    private CacheProperties cacheProperties;
    private BatchExecutionHistory store;

    @BeforeEach
    void setUp() {
        cacheProperties = CacheProperties.builder().location(tempDir.toString()).build();
        store = storeWith(Clock.system(TORONTO));
    }

    @Test
    void finishingARunPersistsExecutionToJson() throws Exception {
        finish(store, "TestJob", 1L, BatchStatus.COMPLETED);

        Optional<BatchExecutionSummary> result = store.getLastExecution("TestJob");
        assertThat(result).isPresent();
        assertThat(result.get().getJobName()).isEqualTo("TestJob");
        assertThat(result.get().getStatus()).isEqualTo("COMPLETED");
        assertThat(result.get().getExecutionId()).isEqualTo(1L);
    }

    @Test
    void finishingARunPrependsNewExecutionsToHistory() throws Exception {
        finish(store, "TestJob", 1L, BatchStatus.COMPLETED);
        finish(store, "TestJob", 2L, BatchStatus.FAILED);
        finish(store, "TestJob", 3L, BatchStatus.COMPLETED);

        List<BatchExecutionSummary> history = store.getExecutionHistory("TestJob", 10);
        assertThat(history).hasSize(3);
        assertThat(history.get(0).getExecutionId()).isEqualTo(3L);
        assertThat(history.get(1).getExecutionId()).isEqualTo(2L);
        assertThat(history.get(2).getExecutionId()).isEqualTo(1L);
    }

    @Test
    void finishingARunTrimsHistoryToCap() throws Exception {
        for (long i = 1; i <= 8; i++) {
            finish(store, "TestJob", i, BatchStatus.COMPLETED);
        }

        List<BatchExecutionSummary> history = store.getExecutionHistory("TestJob", 10);
        assertThat(history).hasSize(5);
        assertThat(history.get(0).getExecutionId()).isEqualTo(8L);
        assertThat(history.get(4).getExecutionId()).isEqualTo(4L);
    }

    @Test
    void finishingARunKeepsHistoryByAgeAndAlwaysTheNewestRun() throws Exception {
        Clock clock = Clock.fixed(Instant.parse("2026-10-02T16:00:00Z"), TORONTO);
        BatchExecutionHistory dated = new BatchExecutionHistory(cacheProperties, gson, 30, 500, "America/Toronto", clock, Set::of);
        finish(dated, "DailyJob", 1L, LocalDateTime.of(2026, 8, 1, 10, 0), LocalDateTime.of(2026, 8, 1, 10, 5));
        finish(dated, "RareJob", 2L, LocalDateTime.of(2026, 8, 2, 10, 0), LocalDateTime.of(2026, 8, 2, 10, 5));
        finish(dated, "DailyJob", 3L, LocalDateTime.of(2026, 9, 20, 10, 0), LocalDateTime.of(2026, 9, 20, 10, 5));
        finish(dated, "DailyJob", 4L, LocalDateTime.of(2026, 10, 2, 10, 0), LocalDateTime.of(2026, 10, 2, 10, 5));

        assertThat(dated.getExecutionHistory("DailyJob", 10)).extracting(BatchExecutionSummary::getExecutionId).containsExactly(4L, 3L);
        // Older than 30 days, but it's the job's last run
        assertThat(dated.getExecutionHistory("RareJob", 10)).extracting(BatchExecutionSummary::getExecutionId).containsExactly(2L);
    }

    @Test
    void finishingARunDropsHistoryOfJobsThatNoLongerExist() throws Exception {
        Files.writeString(tempDir.resolve("batch-executions.json"), """
                {"MetricsUpdateJob": [{"jobName": "MetricsUpdateJob", "status": "COMPLETED",
                  "startTime": "2026-01-09T16:38:16Z", "endTime": "2026-01-09T16:38:17Z"}]}
                """);
        BatchExecutionHistory known = new BatchExecutionHistory(cacheProperties, gson, 30, 500, "America/Toronto",
                Clock.system(TORONTO), () -> Set.of("TestJob"));

        finish(known, "TestJob", 1L, BatchStatus.COMPLETED);

        assertThat(known.getExecutionHistory("MetricsUpdateJob", 10)).isEmpty();
        assertThat(known.getExecutionHistory("TestJob", 10)).hasSize(1);
    }

    @Test
    void finishingARunKeepsHistoryOfJobsSwitchedOffInConfiguration() throws Exception {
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
                .withBean(BatchExecutionHistory.class)
                .run(context -> finish(context.getBean(BatchExecutionHistory.class), "ComicDownloadJob", 1L, BatchStatus.COMPLETED));

        assertThat(store.getExecutionHistory("ComicBackfillJob", 10)).hasSize(1);
        assertThat(store.getExecutionHistory("ComicDownloadJob", 10)).hasSize(1);
    }

    @Test
    void getLastExecutionReturnsEmptyWhenNoHistory() {
        assertThat(store.getLastExecution("NonExistentJob")).isEmpty();
    }

    @Test
    void getExecutionHistoryReturnsEmptyListForUnknownJob() {
        assertThat(store.getExecutionHistory("NonExistentJob", 10)).isEmpty();
    }

    @Test
    void getExecutionHistoryRespectsCountLimit() throws Exception {
        for (long i = 1; i <= 5; i++) {
            finish(store, "TestJob", i, BatchStatus.COMPLETED);
        }

        assertThat(store.getExecutionHistory("TestJob", 3)).hasSize(3);
    }

    @Test
    void getExecutionHistoryForDateRangeFiltersCorrectly() throws Exception {
        finish(store, "TestJob", 1L,
                LocalDateTime.of(2026, 3, 15, 6, 0), LocalDateTime.of(2026, 3, 15, 6, 30));
        finish(store, "TestJob", 2L,
                LocalDateTime.of(2026, 3, 16, 6, 0), LocalDateTime.of(2026, 3, 16, 6, 30));
        finish(store, "TestJob", 3L,
                LocalDateTime.of(2026, 3, 17, 6, 0), LocalDateTime.of(2026, 3, 17, 6, 30));

        List<BatchExecutionSummary> result = store.getExecutionHistoryForDateRange(
                "TestJob", LocalDate.of(2026, 3, 16), LocalDate.of(2026, 3, 17));
        assertThat(result).hasSize(2);
    }

    @Test
    void getExecutionFindsById() throws Exception {
        finish(store, "JobA", 1L, BatchStatus.COMPLETED);
        finish(store, "JobB", 2L, BatchStatus.FAILED);

        Optional<BatchExecutionSummary> result = store.getExecution(2L);
        assertThat(result).isPresent();
        assertThat(result.get().getJobName()).isEqualTo("JobB");
    }

    @Test
    void getExecutionReturnsEmptyForUnknownId() throws Exception {
        finish(store, "TestJob", 1L, BatchStatus.COMPLETED);
        assertThat(store.getExecution(999L)).isEmpty();
    }

    @Test
    void hasJobRunTodayReturnsTrueWhenJobRanToday() throws Exception {
        finish(store, "TestJob", 1L,
                LocalDateTime.now().minusHours(1), LocalDateTime.now());

        assertThat(store.hasJobRunToday("TestJob")).isTrue();
    }

    @Test
    void hasJobRunTodayReturnsFalseWhenJobRanYesterday() throws Exception {
        finish(store, "TestJob", 1L,
                LocalDateTime.now().minusDays(1), LocalDateTime.now().minusDays(1).plusMinutes(30));

        assertThat(store.hasJobRunToday("TestJob")).isFalse();
    }

    @Test
    void getExecutionHistoryForDateRangeUsesTheBatchTimezoneDay() throws Exception {
        // 01:00 UTC on the 29th is 21:00 on the 28th in Toronto
        Files.writeString(tempDir.resolve("batch-executions.json"), """
                {"TestJob": [{"executionId": 1, "jobName": "TestJob", "status": "COMPLETED",
                  "startTime": "2026-09-29T01:00:00Z", "endTime": "2026-09-29T01:30:00Z"}]}
                """);

        assertThat(store.getExecutionHistoryForDateRange("TestJob", LocalDate.of(2026, 9, 28), LocalDate.of(2026, 9, 28))).hasSize(1);
        assertThat(store.getExecutionHistoryForDateRange("TestJob", LocalDate.of(2026, 9, 29), LocalDate.of(2026, 9, 29))).isEmpty();
    }

    @Test
    void hasJobRunTodayUsesBatchTimezoneForToday() throws Exception {
        // 21:00 in Toronto on 2026-09-27 is already 2026-09-28 in UTC
        Clock clock = Clock.fixed(Instant.parse("2026-09-28T01:00:00Z"), ZoneOffset.UTC);
        BatchExecutionHistory torontoStore = storeWith(clock);
        finish(torontoStore, "TestJob", 1L,
                LocalDateTime.of(2026, 9, 27, 7, 30), LocalDateTime.of(2026, 9, 27, 7, 45));

        assertThat(torontoStore.hasJobRunToday("TestJob")).isTrue();
    }

    @Test
    void hasJobRunTodayReturnsFalseAfterMidnightInBatchTimezone() throws Exception {
        // 01:00 in Toronto on 2026-09-28; the job ended late on the 27th
        Clock clock = Clock.fixed(Instant.parse("2026-09-28T05:00:00Z"), ZoneOffset.UTC);
        BatchExecutionHistory torontoStore = storeWith(clock);
        finish(torontoStore, "TestJob", 1L,
                LocalDateTime.of(2026, 9, 27, 22, 0), LocalDateTime.of(2026, 9, 27, 22, 30));

        assertThat(torontoStore.hasJobRunToday("TestJob")).isFalse();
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

        Map<String, List<BatchExecutionSummary>> result = store.parseWithMigration(legacyJson);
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

        Map<String, List<BatchExecutionSummary>> result = store.parseWithMigration(newJson);
        assertThat(result.get("ComicDownloadJob")).hasSize(2);
        assertThat(result.get("ComicDownloadJob").get(0).getExecutionId()).isEqualTo(2L);
    }

    @Test
    void parseWithMigrationTellsAnEmptyHistoryFromNoDocument() {
        assertThat(store.parseWithMigration("{}")).isEmpty();
        assertThat(store.parseWithMigration("")).isNull();
        assertThatThrownBy(() -> store.parseWithMigration("null")).isInstanceOf(JsonParseException.class);
    }

    @Test
    void multipleJobsStoredIndependently() throws Exception {
        finish(store, "JobA", 1L, BatchStatus.COMPLETED);
        finish(store, "JobB", 2L, BatchStatus.FAILED);
        finish(store, "JobA", 3L, BatchStatus.COMPLETED);

        assertThat(store.getExecutionHistory("JobA", 10)).hasSize(2);
        assertThat(store.getExecutionHistory("JobB", 10)).hasSize(1);
    }

    @Test
    void atomicWriteCreatesFileOnFirstExecution() throws Exception {
        finish(store, "TestJob", 1L, BatchStatus.COMPLETED);

        Path jsonFile = tempDir.resolve("batch-executions.json");
        assertThat(Files.exists(jsonFile)).isTrue();
    }

    @Test
    void stableIdIncrementsPersistentlyAcrossInstances() throws Exception {
        finish(store, "TestJob", 1L, BatchStatus.COMPLETED);
        assertThat(store.getLastExecution("TestJob").orElseThrow().getExecutionId()).isEqualTo(1L);

        // Simulate restart: new instance, same JSON file
        var restarted = storeWith(Clock.system(TORONTO));
        // H2 would restart from 1, but stable ID should continue from 2
        finish(restarted, "TestJob", 1L, BatchStatus.COMPLETED);

        List<BatchExecutionSummary> history = restarted.getExecutionHistory("TestJob", 10);
        assertThat(history).hasSize(2);
        assertThat(history.get(0).getExecutionId()).isEqualTo(2L);
        assertThat(history.get(1).getExecutionId()).isEqualTo(1L);
    }

    @Test
    void theIdGivenToATriggerIsTheOneTheRunIsStoredUnder() throws Exception {
        finish(store, "Earlier", 1L, BatchStatus.COMPLETED);
        finish(store, "Earlier", 2L, BatchStatus.COMPLETED);
        // After a restart Spring Batch counts from 1 again
        BatchExecutionHistory restarted = storeWith(Clock.system(TORONTO));

        // Asked for before the run starts; another job starts in between
        long triggered = restarted.stableExecutionId(1L);
        finish(restarted, "Other", 2L, BatchStatus.COMPLETED);
        assertThat(restarted.getExecution(triggered)).isEmpty();
        assertThat(restarted.findSpringBatchId(triggered)).contains(1L);
        start(restarted, "Triggered", 1L);
        finish(restarted, "Triggered", 1L, BatchStatus.COMPLETED);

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
    void concurrentJobsGetDistinctStableIds() throws Exception {
        start(store, "JobA", 1L);
        start(store, "JobB", 2L);

        Optional<BatchExecutionSummary> a = store.getLastExecution("JobA");
        Optional<BatchExecutionSummary> b = store.getLastExecution("JobB");
        assertThat(a).isPresent();
        assertThat(b).isPresent();
        assertThat(a.get().getExecutionId()).isNotEqualTo(b.get().getExecutionId());
    }

    @Test
    void aRunFinishedWithoutAStartedEntryIsPrepended() throws Exception {
        // No STARTED entry was recorded for the run
        finish(store, "TestJob", 1L, BatchStatus.COMPLETED);

        Optional<BatchExecutionSummary> result = store.getLastExecution("TestJob");
        assertThat(result).isPresent();
        assertThat(result.get().getStatus()).isEqualTo("COMPLETED");
        assertThat(result.get().getExecutionId()).isNotNull();
    }

    @Test
    void crashedJobLeavesStartedEntry() throws Exception {
        start(store, "TestJob", 1L);
        // Never finished: a crash

        Optional<BatchExecutionSummary> result = store.getLastExecution("TestJob");
        assertThat(result).isPresent();
        assertThat(result.get().getStatus()).isEqualTo("STARTED");
        assertThat(result.get().getEndTime()).isNull();
    }

    @Test
    void executionsDuringAnOutageAreAddedToTheFileAfterwards() throws Exception {
        Path file = tempDir.resolve("batch-executions.json");
        runJob("TestJob", 1L);
        runJob("OtherJob", 2L);
        start(store, "TestJob", 3L);
        String before = Files.readString(file);

        setReadable(file, false);
        finish(store, "TestJob", 3L, BatchStatus.COMPLETED);
        runJob("TestJob", 4L);
        assertThat(store.getExecutionHistory("TestJob", 10)).extracting(BatchExecutionSummary::getStatus)
                .containsExactly("COMPLETED", "COMPLETED", "COMPLETED");
        assertThat(store.getLastExecution("OtherJob")).as("last known content").isPresent();

        setReadable(file, true);
        assertThat(Files.readString(file)).isEqualTo(before);
        runJob("OtherJob", 5L);

        BatchExecutionHistory reloaded = storeWith(Clock.system(TORONTO));
        assertThat(reloaded.getExecutionHistory("TestJob", 10)).extracting(BatchExecutionSummary::getExecutionId).containsExactly(4L, 3L, 1L);
        assertThat(reloaded.getExecutionHistory("TestJob", 10)).extracting(BatchExecutionSummary::getStatus).containsOnly("COMPLETED");
        assertThat(reloaded.getExecutionHistory("OtherJob", 10)).extracting(BatchExecutionSummary::getExecutionId).containsExactly(5L, 2L);
    }

    @Test
    void aJobStartedAfterARestartDuringAnOutageGetsAFreeIdOnceTheFileIsRead() throws Exception {
        Path file = tempDir.resolve("batch-executions.json");
        runJob("TestJob", 1L);
        setReadable(file, false);
        BatchExecutionHistory restarted = storeWith(Clock.system(TORONTO));
        start(restarted, "TestJob", 1L);

        setReadable(file, true);
        finish(restarted, "TestJob", 1L, BatchStatus.FAILED);

        assertThat(storeWith(Clock.system(TORONTO)).getExecutionHistory("TestJob", 10))
                .extracting(BatchExecutionSummary::getExecutionId, BatchExecutionSummary::getStatus)
                .containsExactly(tuple(2L, "FAILED"), tuple(1L, "COMPLETED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{not json", "", "null", "[]"})
    void aCorruptFileIsKeptAside(String content) throws Exception {
        Files.writeString(tempDir.resolve("batch-executions.json"), content);

        runJob("TestJob", 1L);

        assertThat(store.getExecutionHistory("TestJob", 10)).hasSize(1);
        try (Stream<Path> files = Files.list(tempDir)) {
            assertThat(files.filter(file -> file.getFileName().toString().startsWith("batch-executions.json.corrupt-"))).singleElement()
                    .satisfies(aside -> assertThat(Files.readString(aside)).isEqualTo(content));
        }
    }

    private void runJob(String jobName, long h2Id) throws Exception {
        start(store, jobName, h2Id);
        finish(store, jobName, h2Id, BatchStatus.COMPLETED);
    }

    @Test
    void anIdGivenToATriggerDuringAnOutageNeverReplacesTheRunThatHasIt() throws Exception {
        Path file = tempDir.resolve("batch-executions.json");
        runJob("TestJob", 1L);
        setReadable(file, false);
        BatchExecutionHistory restarted = storeWith(Clock.system(TORONTO));
        BatchExecutionSummary laterRun = execution("TestJob", BatchStatus.FAILED);
        laterRun.setStartTime(laterRun.getStartTime().plusHours(1));
        // Nothing has been read since the restart, so this is an id the file already holds
        assertThat(restarted.stableExecutionId(1L)).isEqualTo(1L);
        restarted.recordStarted(1L, laterRun.toBuilder().status("STARTED").endTime(null).build());

        setReadable(file, true);
        restarted.recordFinished(1L, laterRun);

        assertThat(storeWith(Clock.system(TORONTO)).getExecutionHistory("TestJob", 10))
                .extracting(BatchExecutionSummary::getExecutionId, BatchExecutionSummary::getStatus)
                .containsExactly(tuple(2L, "FAILED"), tuple(1L, "COMPLETED"));
    }

    private static void setReadable(Path file, boolean readable) throws IOException {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(readable ? "rw-------" : "---------"));
    }

    private static void start(BatchExecutionHistory store, String jobName, long springBatchId) throws IOException {
        store.recordStarted(springBatchId, execution(jobName, BatchStatus.STARTED));
    }

    private static void finish(BatchExecutionHistory store, String jobName, long springBatchId, BatchStatus status) throws IOException {
        store.recordFinished(springBatchId, execution(jobName, status));
    }

    private static void finish(BatchExecutionHistory store, String jobName, long springBatchId, LocalDateTime start, LocalDateTime end) throws IOException {
        store.recordFinished(springBatchId, execution(jobName, BatchStatus.COMPLETED, start, end));
    }

    private static BatchExecutionSummary execution(String jobName, BatchStatus status) {
        return execution(jobName, status, LocalDateTime.of(2026, 3, 17, 6, 0, 0), status == BatchStatus.STARTED ? null : LocalDateTime.of(2026, 3, 17, 6, 30, 0));
    }

    /** As the listener hands it over: Spring Batch's times, in the JVM's zone, converted to Toronto's. */
    private static BatchExecutionSummary execution(String jobName, BatchStatus status, LocalDateTime start, LocalDateTime end) {
        return BatchExecutionSummary.builder().jobName(jobName).status(status.name())
                .startTime(DateTimeUtils.toOffset(start, TORONTO)).endTime(DateTimeUtils.toOffset(end, TORONTO)).build();
    }

    /** A Toronto history that keeps everything for 100 years, capped at 5 runs per job, and knows no job names (prunes none). */
    private BatchExecutionHistory storeWith(Clock clock) {
        return new BatchExecutionHistory(cacheProperties, gson, 36500, 5, "America/Toronto", clock, Set::of);
    }
}
