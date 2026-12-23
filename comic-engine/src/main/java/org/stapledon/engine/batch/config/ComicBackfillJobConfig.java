package org.stapledon.engine.batch.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.batch.infrastructure.item.ItemReader;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.item.support.ListItemReader;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;

import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.SaveResult;
import org.stapledon.engine.batch.BackfillRun;
import org.stapledon.engine.batch.BackfillStateService;
import org.stapledon.engine.batch.BackfillTask;
import org.stapledon.engine.batch.BatchExecutionHistory;
import org.stapledon.engine.batch.ComicBackfillService;
import org.stapledon.engine.batch.JsonBatchExecutionTracker;
import org.stapledon.engine.batch.scheduler.CronJobScheduler;
import org.stapledon.engine.batch.scheduler.JobParameterDefinition;
import org.stapledon.engine.batch.scheduler.JobParameterDefinition.Option;
import org.stapledon.engine.source.SourceRegistry;

/**
 * Spring Batch configuration for comic backfill job. Gradually backfills missing comic strips: recent days first, then older history.
 * <p>
 * The job runs at every cron time (several times a day), but a scheduled run is skipped without any web request when
 * {@link ComicBackfillService#hasMissingStrips(String)} finds nothing to do. Failures are recorded in {@link BackfillStateService} so later runs can
 * skip them. {@link ArchiveBackfillJobConfig} fetches full archives.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "batch.comic-backfill.enabled", havingValue = "true", matchIfMissing = true)
public class ComicBackfillJobConfig {

    private final ComicBackfillService backfillService;
    private final BackfillStateService backfillState;

    @Value("${batch.comic-backfill.chunk-size:10}")
    private int chunkSize;

    @Value("${batch.comic-backfill.delay-between-comics-ms:2000}")
    private long delayBetweenComics;

    @Value("${batch.comic-backfill.cron}")
    private String cronExpression;

    @Value("${batch.timezone}")
    private String timezone;

    /**
     * Scheduler for ComicBackfillJob - runs at every configured cron time, skipping runs with nothing to backfill. Triggered by SchedulerTriggers component.
     */
    @Bean
    public CronJobScheduler comicBackfillJobScheduler(@Qualifier("comicBackfillJob") Job comicBackfillJob, JobOperator jobOperator, BatchExecutionHistory history,
            SourceRegistry sourceRegistry) {
        List<JobParameterDefinition> parameters = List.of(
                new JobParameterDefinition("source", "Source Filter", "ENUM", false, "ALL", sourceRegistry.jobSourceOptions()),
                new JobParameterDefinition("comic", "Comic ID (blank for all)", "INTEGER", false, null, null),
                new JobParameterDefinition("resetState", "Forget given-up dates and learned horizons", "ENUM", false, "false",
                        List.of(new Option("false", "No"),
                                new Option("true", "Yes"))));
        CronJobScheduler scheduler = new CronJobScheduler(comicBackfillJob, cronExpression, timezone, jobOperator, history,
                "Backfills missing comic strips: recent days first, then older gaps", parameters);
        scheduler.setMultipleRunsPerDay(true);
        scheduler.setPrecondition(() -> backfillService.hasMissingStrips(null), "nothing to backfill");
        return scheduler;
    }

    /**
     * Main job for comic backfill.
     */
    @Bean
    @Qualifier("comicBackfillJob")
    public Job comicBackfillJob(JobRepository jobRepository, @Qualifier("comicBackfillStep") Step comicBackfillStep, JsonBatchExecutionTracker jsonBatchExecutionTracker) {

        return new JobBuilder("ComicBackfillJob", jobRepository)
                .listener(jsonBatchExecutionTracker)
                .start(comicBackfillStep).build();
    }

    /**
     * Step for processing comic backfill tasks. Writes the backfill state once more when the step ends, in case the last chunk had nothing to write.
     */
    @Bean
    @Qualifier("comicBackfillStep")
    public Step comicBackfillStep(JobRepository jobRepository, PlatformTransactionManager transactionManager, @Qualifier("backfillTaskReader") ItemReader<BackfillTask> backfillTaskReader,
            @Qualifier("backfillTaskProcessor") ItemProcessor<BackfillTask, ComicDownloadResult> backfillTaskProcessor,
            @Qualifier("backfillTaskWriter") ItemWriter<ComicDownloadResult> backfillTaskWriter) {

        return new StepBuilder("comicBackfillStep", jobRepository).<BackfillTask, ComicDownloadResult>chunk(chunkSize).transactionManager(transactionManager).reader(backfillTaskReader)
                .processor(backfillTaskProcessor).writer(backfillTaskWriter).listener(new StepExecutionListener() {
                    @Override
                    public ExitStatus afterStep(StepExecution stepExecution) {
                        backfillState.flush();
                        log.info("Backfill step {}: read={}, filtered={} (cached or source stopped), written={}, skipped={}",
                                stepExecution.getExitStatus().getExitCode(), stepExecution.getReadCount(), stepExecution.getFilterCount(),
                                stepExecution.getWriteCount(), stepExecution.getSkipCount());
                        return stepExecution.getExitStatus();
                    }
                }).build();
    }

    /**
     * Reader that provides the list of backfill tasks (comic + date pairs). Uses @StepScope so findMissingStrips() is called when the job runs, not at application startup. Accepts an
     * optional "source" job parameter to filter by comic source, an optional "comic" id to backfill just that comic, and "resetState=true" to forget
     * what earlier runs learned about them first.
     */
    @Bean
    @StepScope
    @Qualifier("backfillTaskReader")
    public ItemReader<BackfillTask> backfillTaskReader(@Value("#{jobParameters['source']}") String sourceFilter,
            @Value("#{jobParameters['comic']}") String comicFilter,
            @Value("#{jobParameters['resetState']}") String resetState) {
        Integer comicId = parseComicId(comicFilter);
        if (Boolean.parseBoolean(resetState)) {
            backfillState.reset(sourceFilter, comicId);
        }
        log.debug("Building backfill task list for job execution (sourceFilter={}, comic={})", sourceFilter, comicId);
        List<BackfillTask> tasks = backfillService.findMissingStrips(sourceFilter, comicId);
        if (tasks.isEmpty()) {
            log.info("No missing strips found - backfill has nothing to process");
        } else {
            log.info("Backfill reader prepared {} tasks (chunk size: {}, delay: {}ms)", tasks.size(), chunkSize, delayBetweenComics);
        }
        return new ListItemReader<>(tasks);
    }

    /**
     * Processor that downloads one strip through a {@link BackfillRun}, which skips the rest of a source that refuses us. Step-scoped, so each run starts
     * with no source stopped.
     */
    @Bean
    @StepScope
    @Qualifier("backfillTaskProcessor")
    public ItemProcessor<BackfillTask, ComicDownloadResult> backfillTaskProcessor() {
        BackfillRun run = backfillService.newRun();
        return task -> {
            if (run.isStopped(task)) {
                log.debug("Skipping {} backfill for {} - stopped this run", task.comic().getSource(), task.comic().getName());
                return null;
            }
            // A small delay between comics avoids overwhelming sources. An interrupted one fails the step: the app is shutting down
            Thread.sleep(delayBetweenComics);
            log.info("Backfilling {} for {}", task.comic().getName(), task.target());
            return run.download(task, backfillService.strategyFor(task.comic())).orElse(null);
        };
    }

    /**
     * The "comic" job parameter as a comic id, or null when it is blank. A value that isn't a number is ignored with a warning.
     */
    static Integer parseComicId(String comicFilter) {
        if (comicFilter == null || comicFilter.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(comicFilter.trim());
        } catch (NumberFormatException _) {
            log.warn("Ignoring backfill comic parameter '{}': not a comic id", comicFilter);
            return null;
        }
    }

    /**
     * Writer that logs the backfill results and writes what this chunk taught the backfill state.
     */
    @Bean
    @Qualifier("backfillTaskWriter")
    public ItemWriter<ComicDownloadResult> backfillTaskWriter() {
        return chunk -> {
            int successCount = 0;
            int duplicateCount = 0;
            int failureCount = 0;

            for (ComicDownloadResult result : chunk.getItems()) {
                if (result.isSuccessful() && result.getSaveOutcome() == SaveResult.Outcome.DUPLICATE_SKIPPED) {
                    duplicateCount++;
                    log.info("Backfill got a duplicate image: {} for {}", result.getRequest().getComicName(), result.getRequest().getDate());
                } else if (result.isSuccessful()) {
                    successCount++;
                    log.info("Successfully backfilled: {} for {}", result.getRequest().getComicName(), result.getRequest().getDate());
                } else {
                    failureCount++;
                    // Whatever failed has logged it at the right level
                    log.debug("Failed to backfill: {} for {} - {}", result.getRequest().getComicName(), result.getRequest().getDate(), result.getErrorMessage());
                }
            }

            log.info("Backfill chunk complete: {} successful, {} duplicate, {} failed", successCount, duplicateCount, failureCount);
            backfillState.flush();
        };
    }
}
