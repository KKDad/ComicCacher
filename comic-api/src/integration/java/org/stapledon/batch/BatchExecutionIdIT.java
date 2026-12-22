package org.stapledon.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.stapledon.api.dto.batch.BatchJobDto;
import org.stapledon.api.resolver.BatchJobResolver;
import org.stapledon.engine.batch.BatchJobMonitoringService;
import org.stapledon.engine.batch.logging.BatchJobLogService;
import org.stapledon.engine.batch.scheduler.DailyJobScheduler;
import org.stapledon.engine.batch.scheduler.SchedulerStateService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Integration test for execution ids: the id a trigger returns must find the same run, and its log, in every other query, although Spring Batch's own ids
 * start at 1 in each new context.
 */
class BatchExecutionIdIT extends AbstractBatchJobIntegrationTest {

    private static final String JOB = "ImageMetadataBackfillJob";
    private static final int EARLIER_ID = 1000;

    @Autowired
    @Qualifier("imageMetadataBackfillJobScheduler")
    private DailyJobScheduler scheduler;

    @Autowired private BatchJobMonitoringService monitoringService;

    @Autowired private SchedulerStateService schedulerStateService;

    @Autowired private BatchJobLogService batchJobLogService;

    @Test
    void theIdATriggerReturnsFindsThatRunEverywhere() throws Exception {
        // Built here with this one scheduler: the context's list also holds nameless mocks of the disabled jobs
        BatchJobResolver resolver = new BatchJobResolver(monitoringService, List.of(scheduler), schedulerStateService, batchJobLogService, clock);
        OffsetDateTime yesterday = OffsetDateTime.now(clock).minusDays(1);
        Files.writeString(Path.of(BATCH_CACHE_DIR, "batch-executions.json"), """
                {"%s": [{"executionId": %d, "jobName": "%s", "status": "COMPLETED", "startTime": "%s", "endTime": "%s"}]}
                """.formatted(JOB, EARLIER_ID, JOB, yesterday, yesterday));

        BatchJobDto triggered = resolver.triggerJob(JOB, null).batchJob();
        int id = (int) triggered.executionId();

        assertThat(id).isGreaterThan(EARLIER_ID);
        await().atMost(Duration.ofSeconds(30)).until(() -> resolver.batchJob(id).status().equals("COMPLETED"));
        await().atMost(Duration.ofSeconds(5)).until(() -> resolver.recentBatchJobs(10).stream().anyMatch(job -> job.executionId() == id && job.endTime() != null));
        assertThat(resolver.batchJob(id).jobName()).isEqualTo(JOB);
        assertThat(resolver.batchJobLog(id, JOB)).contains(JOB);
        assertThat(resolver.batchJob(EARLIER_ID).startTime()).isEqualTo(yesterday);
    }
}
