package org.stapledon.engine.batch.config;

import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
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
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.engine.batch.BatchExecutionHistory;
import org.stapledon.engine.batch.JsonBatchExecutionTracker;
import org.stapledon.engine.batch.scheduler.CatchUpWeight;
import org.stapledon.engine.batch.scheduler.CronJobScheduler;
import org.stapledon.engine.batch.scheduler.JobParameterDefinition;
import org.stapledon.engine.management.StripDownloadService;
import org.stapledon.engine.source.SourceRegistry;

/**
 * Spring Batch configuration for ComicDownloadJob, the daily download of every comic.
 */
@Slf4j
@ToString
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "batch.comic-download.enabled", havingValue = "true", matchIfMissing = true)
public class ComicDownloadJobConfig {

    private final StripDownloadService stripDownloads;
    private final Clock clock;

    @Value("${batch.comic-download.cron}")
    private String cronExpression;

    @Value("${batch.timezone}")
    private String timezone;

    /**
     * Scheduler for ComicDownloadJob - runs daily at configured cron time. Triggered by SchedulerTriggers component. Its startup makeup run
     * goes after PromoteFromDevJob's, which copies strips it would otherwise fetch, and before the maintenance jobs', so today's strips aren't
     * held up behind them.
     */
    @Bean
    @CatchUpWeight(-5)
    public CronJobScheduler comicDownloadJobScheduler(@Qualifier("comicDownloadJob") Job comicDownloadJob, JobOperator jobOperator, BatchExecutionHistory history,
            SourceRegistry sourceRegistry) {
        List<JobParameterDefinition> parameters = List.of(
                new JobParameterDefinition("source", "Source Filter", "ENUM", false, "ALL", sourceRegistry.jobSourceOptions()));
        return new CronJobScheduler(comicDownloadJob, cronExpression, timezone, jobOperator, history,
                "Downloads today's comic strips from all enabled sources", parameters);
    }

    /**
     * Main job for daily comic retrieval.
     */
    @Bean
    @Primary
    public Job comicDownloadJob(JobRepository jobRepository, @Qualifier("comicRetrievalStep") Step comicRetrievalStep, JsonBatchExecutionTracker jsonBatchExecutionTracker) {

        return new JobBuilder("ComicDownloadJob", jobRepository).listener(jsonBatchExecutionTracker)
                .start(comicRetrievalStep).build();
    }

    /**
     * Step for processing comic retrieval.
     */
    @Bean
    public Step comicRetrievalStep(JobRepository jobRepository, PlatformTransactionManager transactionManager, ItemReader<LocalDate> dateReader,
            @Qualifier("comicProcessor") ItemProcessor<LocalDate, List<ComicDownloadResult>> comicProcessor, ItemWriter<List<ComicDownloadResult>> comicResultWriter) {

        return new StepBuilder("comicRetrievalStep", jobRepository).<LocalDate, List<ComicDownloadResult>>chunk(1).transactionManager(transactionManager).reader(dateReader)
                .processor(comicProcessor).writer(comicResultWriter).build();
    }

    /**
     * Reader that provides the target date for comic downloads. Uses @StepScope so the date is captured at job execution time and the underlying ListItemReader is recreated per run.
     * A singleton ListItemReader would be exhausted after the first execution and silently no-op forever.
     */
    @Bean
    @StepScope
    public ItemReader<LocalDate> dateReader() {
        LocalDate targetDate = LocalDate.now(clock);
        log.info("Comic download target date: {} ({})", targetDate, targetDate.getDayOfWeek());
        return new ListItemReader<>(List.of(targetDate));
    }

    /**
     * Processor that handles downloading and saving comics for a date. Accepts an optional "source" job parameter to filter by comic source.
     */
    @Bean
    @StepScope
    @Qualifier("comicProcessor")
    public ItemProcessor<LocalDate, List<ComicDownloadResult>> comicProcessor(@Value("#{jobParameters['source']}") String sourceFilter) {
        return date -> {
            log.info("Processing comics for date: {} ({}, sourceFilter={})", date, date.getDayOfWeek(), sourceFilter);
            long startTime = System.currentTimeMillis();

            // Management facade handles download + save + metadata update
            List<ComicDownloadResult> results = stripDownloads.downloadStripsForDate(date, sourceFilter);

            long duration = System.currentTimeMillis() - startTime;

            if (results.isEmpty()) {
                log.info("No comics returned for download on {} - all comics were filtered upstream", date);
            } else {
                long successCount = results.stream().filter(ComicDownloadResult::isSuccessful).count();
                long failureCount = results.size() - successCount;
                log.info("Completed processing {} comics in {}ms: {} successful, {} failed", results.size(), duration, successCount, failureCount);
            }

            return results;
        };
    }

    /**
     * Writer that handles the results (logging summary).
     */
    @Bean
    public ItemWriter<List<ComicDownloadResult>> comicResultWriter() {
        return chunk -> {
            for (List<ComicDownloadResult> results : chunk.getItems()) {
                for (ComicDownloadResult result : results) {
                    if (result.isSuccessful()) {
                        log.info("Successfully downloaded: {} for {}", result.getRequest().getComicName(), result.getRequest().getDate());
                    } else {
                        // Whatever failed has logged it at the right level
                        log.debug("Failed to process: {} for {} - {}", result.getRequest().getComicName(), result.getRequest().getDate(), result.getErrorMessage());
                    }
                }
            }
        };
    }
}
