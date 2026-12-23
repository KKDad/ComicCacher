package org.stapledon.engine.batch;

import java.util.Set;

/**
 * Base configuration for Spring Batch jobs. Holds the names and conventions the batch jobs share.
 *
 * <p>
 * All batch jobs in ComicCacher follow these conventions:
 * <ul>
 * <li>Job names end with "Job" suffix (e.g., ComicDownloadJob)</li>
 * <li>All jobs run in {@code batch.timezone} (cron schedules, and what "today" is via the application Clock)</li>
 * <li>All jobs use JsonBatchExecutionTracker for execution history</li>
 * <li>Each job has a CronJobScheduler bean, which SchedulerTriggers registers at the job's cron times</li>
 * </ul>
 *
 * <p>
 * Timezone Configuration: each scheduler gets {@code batch.timezone}, and its cron trigger runs in it; never rely on the JVM's default zone.
 *
 * <p>
 * Execution Tracking: All jobs automatically export execution summaries to: {@code ${comics.cache.location}/batch-executions.json}
 *
 * <p>
 * Example Job Configuration:
 *
 * <pre>
 * &#64;Bean
 * public Job myJob(JobRepository jobRepository, Step myStep, JsonBatchExecutionTracker tracker) {
 *     return new JobBuilder("MyJob", jobRepository).listener(tracker).start(myStep).build();
 * }
 * </pre>
 */
public final class BatchJobBaseConfig {

    private BatchJobBaseConfig() {
        // Utility class
    }

    /**
     * Every batch job this version has, including those switched off in configuration, which have no beans to look up. Their history is kept
     * and listed, and the startup log names them. When adding a new batch job, add its name here.
     */
    public static final Set<String> KNOWN_JOBS = Set.of("ArchiveBackfillJob", "AvatarBackfillJob", "ComicBackfillJob", "ComicDownloadJob", "ImageMetadataBackfillJob",
            "MetricsArchiveJob", "PromoteFromDevJob", "RetrievalRecordPurgeJob", "SourceCatalogJob");
}
