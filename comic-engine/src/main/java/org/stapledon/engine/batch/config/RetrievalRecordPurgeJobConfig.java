package org.stapledon.engine.batch.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import org.stapledon.common.service.RetrievalStatusService;
import org.stapledon.engine.batch.BatchExecutionHistory;
import org.stapledon.engine.batch.JsonBatchExecutionTracker;
import org.stapledon.engine.batch.logging.BatchJobLogService;
import org.stapledon.engine.batch.scheduler.DailyJobScheduler;
import org.stapledon.engine.batch.scheduler.JobParameterDefinition;

/**
 * Spring Batch configuration for retrieval record purge job. Purges old retrieval records and batch log files to prevent unbounded growth.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "batch.record-purge.enabled", havingValue = "true", matchIfMissing = true)
public class RetrievalRecordPurgeJobConfig {

    private final BatchJobLogService batchJobLogService;
    private final RetrievalStatusService retrievalStatusService;
    private final Clock clock;

    @Value("${batch.record-purge.days-to-keep:30}")
    private int daysToKeep;

    @Value("${batch.record-purge.cron}")
    private String cronExpression;

    @Value("${batch.timezone}")
    private String timezone;

    private static final List<JobParameterDefinition> PURGE_PARAMETERS = List.of(
            new JobParameterDefinition("daysToKeep", "Days to Keep", "INTEGER", false, "30", null)
    );

    /**
     * Scheduler for RetrievalRecordPurgeJob - runs daily at configured cron time. Triggered by SchedulerTriggers component.
     */
    @Bean
    public DailyJobScheduler retrievalRecordPurgeJobScheduler(@Qualifier("retrievalRecordPurgeJob") Job retrievalRecordPurgeJob, JobOperator jobOperator, BatchExecutionHistory history) {
        return new DailyJobScheduler(retrievalRecordPurgeJob, cronExpression, timezone, jobOperator, history,
                "Purges old retrieval records and batch log files beyond the retention window", PURGE_PARAMETERS);
    }

    /**
     * Job for purging old retrieval records and batch log files.
     */
    @Bean
    public Job retrievalRecordPurgeJob(JobRepository jobRepository, @Qualifier("recordPurgeStep") Step recordPurgeStep, @Qualifier("logPurgeStep") Step logPurgeStep,
                                       JsonBatchExecutionTracker jsonBatchExecutionTracker) {

        return new JobBuilder("RetrievalRecordPurgeJob", jobRepository)
                .listener(jsonBatchExecutionTracker)
                .start(recordPurgeStep)
                .next(logPurgeStep)
                .build();
    }

    /**
     * Step for performing record purge.
     */
    @Bean
    public Step recordPurgeStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                                @Qualifier("recordPurgeTasklet") Tasklet recordPurgeTasklet) {

        return new StepBuilder("recordPurgeStep", jobRepository).tasklet(recordPurgeTasklet, transactionManager).build();
    }

    /**
     * Tasklet that performs the actual record purge. Accepts an optional "daysToKeep" job parameter to override the configured retention period.
     */
    @Bean
    @StepScope
    @Qualifier("recordPurgeTasklet")
    public Tasklet recordPurgeTasklet(@Value("#{jobParameters['daysToKeep']}") String daysToKeepParam) {
        return (contribution, chunkContext) -> {
            int effectiveDays = daysToKeepParam != null ? Integer.parseInt(daysToKeepParam) : daysToKeep;
            LocalDate cutoffDate = LocalDate.now(clock).minusDays(effectiveDays);
            log.info("Starting retrieval record purge (keeping last {} days, cutoff date: {})", effectiveDays, cutoffDate);

            long startTime = System.currentTimeMillis();
            int purgedCount = retrievalStatusService.purgeOldRecords(effectiveDays);
            long duration = System.currentTimeMillis() - startTime;

            if (purgedCount > 0) {
                log.info("Retrieval record purge completed in {}ms: purged {} records older than {}", duration, purgedCount, cutoffDate);
            } else {
                log.info("Retrieval record purge completed in {}ms: no records older than {} to purge", duration, cutoffDate);
            }

            return RepeatStatus.FINISHED;
        };
    }

    /**
     * Step for purging old batch log files.
     */
    @Bean
    public Step logPurgeStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                             @Qualifier("logPurgeTasklet") Tasklet logPurgeTasklet) {

        return new StepBuilder("logPurgeStep", jobRepository).tasklet(logPurgeTasklet, transactionManager).build();
    }

    /**
     * Tasklet that purges old batch log files. Uses the same "daysToKeep" parameter as record purge.
     */
    @Bean
    @StepScope
    @Qualifier("logPurgeTasklet")
    public Tasklet logPurgeTasklet(@Value("#{jobParameters['daysToKeep']}") String daysToKeepParam) {
        return (contribution, chunkContext) -> {
            int effectiveDays = daysToKeepParam != null ? Integer.parseInt(daysToKeepParam) : daysToKeep;
            log.info("Starting batch log file purge (keeping last {} days)", effectiveDays);

            long startTime = System.currentTimeMillis();
            int purgedCount = batchJobLogService.purgeOldLogFiles(effectiveDays);
            long duration = System.currentTimeMillis() - startTime;

            if (purgedCount > 0) {
                log.info("Batch log file purge completed in {}ms: deleted {} log files", duration, purgedCount);
            } else {
                log.info("Batch log file purge completed in {}ms: no old log files to delete", duration);
            }

            return RepeatStatus.FINISHED;
        };
    }
}
