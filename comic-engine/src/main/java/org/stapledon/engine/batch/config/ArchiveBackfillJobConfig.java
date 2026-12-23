package org.stapledon.engine.batch.config;

import lombok.RequiredArgsConstructor;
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

import java.util.List;

import org.stapledon.engine.batch.ArchiveBackfillService;
import org.stapledon.engine.batch.ArchiveBackfillService.ArchiveRunResult;
import org.stapledon.engine.batch.BackfillStateService;
import org.stapledon.engine.batch.BatchExecutionHistory;
import org.stapledon.engine.batch.JsonBatchExecutionTracker;
import org.stapledon.engine.batch.scheduler.CronJobScheduler;
import org.stapledon.engine.batch.scheduler.JobParameterDefinition;
import org.stapledon.engine.batch.scheduler.JobParameterDefinition.Option;
import org.stapledon.engine.source.SourceRegistry;

/**
 * Spring Batch configuration for ArchiveBackfillJob, which fetches the whole archive of the comics that want it. It is separate from ComicBackfillJob
 * because a run lasts hours, and must not hold up the other sources' recent strips. A scheduled run is skipped without any web request when no archive
 * has anything left to fetch, and is not launched while another is in progress.
 */
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "batch.archive-backfill.enabled", havingValue = "true", matchIfMissing = true)
public class ArchiveBackfillJobConfig {

    public static final String JOB_NAME = "ArchiveBackfillJob";

    private final ArchiveBackfillService archiveBackfill;
    private final BackfillStateService backfillState;

    @Value("${batch.archive-backfill.cron}")
    private String cronExpression;

    @Value("${batch.timezone}")
    private String timezone;

    /**
     * Scheduler for ArchiveBackfillJob. Triggered by SchedulerTriggers component.
     */
    @Bean
    public CronJobScheduler archiveBackfillJobScheduler(@Qualifier("archiveBackfillJob") Job archiveBackfillJob, JobOperator jobOperator, BatchExecutionHistory history,
            SourceRegistry sourceRegistry) {
        List<JobParameterDefinition> parameters = List.of(
                new JobParameterDefinition("source", "Source Filter", "ENUM", false, "ALL", sourceRegistry.jobSourceOptions()),
                new JobParameterDefinition("comic", "Comic ID (blank for all)", "INTEGER", false, null, null),
                new JobParameterDefinition("resetState", "Try given-up strips again and recheck complete archives", "ENUM", false, "false",
                        List.of(new Option("false", "No"),
                                new Option("true", "Yes"))));
        CronJobScheduler scheduler = new CronJobScheduler(archiveBackfillJob, cronExpression, timezone, jobOperator, history,
                "Fetches the full archive of the comics that want it, then never again", parameters);
        scheduler.setMultipleRunsPerDay(true);
        scheduler.setPrecondition(archiveBackfill::hasMissingStrips, "every archive is complete, or copied from dev");
        return scheduler;
    }

    /**
     * The archive backfill job.
     */
    @Bean
    public Job archiveBackfillJob(JobRepository jobRepository, @Qualifier("archiveBackfillStep") Step archiveBackfillStep,
            JsonBatchExecutionTracker jsonBatchExecutionTracker) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .listener(jsonBatchExecutionTracker)
                .start(archiveBackfillStep)
                .build();
    }

    /**
     * The single step: fetch what is missing from every archive.
     */
    @Bean
    public Step archiveBackfillStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
            @Qualifier("archiveBackfillTasklet") Tasklet archiveBackfillTasklet) {
        return new StepBuilder("archiveBackfillStep", jobRepository)
                .tasklet(archiveBackfillTasklet, transactionManager)
                .build();
    }

    /**
     * Fetches missing archive strips, optionally only one "source" or one "comic". With "resetState=true" it first forgets what was learned about them.
     */
    @Bean
    @StepScope
    public Tasklet archiveBackfillTasklet(@Value("#{jobParameters['source']}") String source, @Value("#{jobParameters['comic']}") String comic,
            @Value("#{jobParameters['resetState']}") String resetState) {
        return (contribution, _) -> {
            Integer comicId = ComicBackfillJobConfig.parseComicId(comic);
            if (Boolean.parseBoolean(resetState)) {
                backfillState.reset(source, comicId);
            }
            ArchiveRunResult result = archiveBackfill.run(source, comicId);
            contribution.incrementWriteCount(result.saved());
            return RepeatStatus.FINISHED;
        };
    }
}
