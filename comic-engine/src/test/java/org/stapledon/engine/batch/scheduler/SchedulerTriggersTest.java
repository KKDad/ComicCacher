package org.stapledon.engine.batch.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.SimpleTriggerContext;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.service.AnalysisService;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.RetrievalStatusService;
import org.stapledon.common.service.ValidationService;
import org.stapledon.engine.batch.ArchiveBackfillService;
import org.stapledon.engine.batch.BackfillStateService;
import org.stapledon.engine.batch.BatchExecutionHistory;
import org.stapledon.engine.batch.BatchJobBaseConfig;
import org.stapledon.engine.batch.ComicBackfillService;
import org.stapledon.engine.batch.JsonBatchExecutionTracker;
import org.stapledon.engine.batch.StripTextMigrationService;
import org.stapledon.engine.batch.config.AvatarBackfillJobConfig;
import org.stapledon.engine.batch.logging.BatchJobLogService;
import org.stapledon.engine.health.SchedulerHealthCheck;
import org.stapledon.engine.management.ComicAvatarService;
import org.stapledon.engine.management.StripDownloadService;
import org.stapledon.engine.promotion.ArchivePromotionService;
import org.stapledon.engine.promotion.DevInstance;
import org.stapledon.engine.promotion.DevPromotionService;
import org.stapledon.engine.source.CatalogDetailsService;
import org.stapledon.engine.source.CatalogRefreshService;
import org.stapledon.engine.source.CatalogThumbnailService;
import org.stapledon.engine.source.SourceRegistry;
import org.stapledon.engine.source.StartDetectionService;
import org.stapledon.engine.storage.ImageMetadataRepository;
import org.stapledon.metrics.service.MetricsArchiveService;

/**
 * Starts the real job configurations, found by component scan, on mocked services.
 */
class SchedulerTriggersTest {

    /** The {@code batch.<key>} of each job, and the job it switches. */
    private static final Map<String, String> JOBS = Map.of(
            "archive-backfill", "ArchiveBackfillJob",
            "avatar-backfill", "AvatarBackfillJob",
            "comic-backfill", "ComicBackfillJob",
            "comic-download", "ComicDownloadJob",
            "image-backfill", "ImageMetadataBackfillJob",
            "metrics-archive", "MetricsArchiveJob",
            "promote-from-dev", "PromoteFromDevJob",
            "record-purge", "RetrievalRecordPurgeJob",
            "source-catalog", "SourceCatalogJob");

    static Stream<String> jobKeys() {
        return JOBS.keySet().stream().sorted();
    }

    @Test
    void schedulesEveryKnownJob() {
        jobContext().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(scheduledJobs(context)).containsExactlyInAnyOrderElementsOf(BatchJobBaseConfig.KNOWN_JOBS);
            assertThat(context.getBeansOfType(Job.class).values()).extracting(Job::getName).containsExactlyInAnyOrderElementsOf(BatchJobBaseConfig.KNOWN_JOBS);
        });
    }

    @ParameterizedTest
    @MethodSource("jobKeys")
    void schedulesTheOtherJobsWhenOneIsSwitchedOff(String key) {
        Set<String> others = JOBS.values().stream().filter(job -> !job.equals(JOBS.get(key))).collect(Collectors.toSet());

        jobContext().withPropertyValues("batch." + key + ".enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(scheduledJobs(context)).containsExactlyInAnyOrderElementsOf(others);
            assertThat(context.getBean(SchedulerHealthCheck.class).health().getStatus()).isEqualTo(Status.UP);
        });
    }

    @Test
    void startsWithEveryJobSwitchedOff() {
        jobContext().withPropertyValues(jobKeys().map(key -> "batch." + key + ".enabled=false").toArray(String[]::new)).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(scheduledJobs(context)).isEmpty();
            assertThat(context.getBean(SchedulerHealthCheck.class).health().getStatus()).isEqualTo(Status.UP);
        });
    }

    @ParameterizedTest
    @CsvSource({"America/Toronto, 2026-12-01T11:00:00Z", "Pacific/Auckland, 2026-12-01T17:00:00Z"})
    void triggersInTheSchedulersTimezone(String timezone, Instant expected) {
        ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();

        new SchedulerTriggers(List.of(scheduler("0 0 6 * * ?", timezone))).configureTasks(registrar);

        Clock clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
        assertThat(registrar.getCronTaskList()).singleElement()
                .satisfies(task -> assertThat(task.getTrigger().nextExecution(new SimpleTriggerContext(clock))).isEqualTo(expected));
    }

    @Test
    void leavesAJobWithADisabledCronWithoutATrigger() {
        ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
        CronJobScheduler disabled = mock(CronJobScheduler.class);
        when(disabled.getCronExpression()).thenReturn("-");

        new SchedulerTriggers(List.of(disabled)).configureTasks(registrar);

        assertThat(registrar.hasTasks()).isFalse();
    }

    @Test
    void aLongJobDoesNotHoldUpTheOthers() {
        CountDownLatch otherRan = new CountDownLatch(1);
        CountDownLatch longJobDone = new CountDownLatch(1);
        AtomicBoolean otherRanDuringLongJob = new AtomicBoolean();
        AtomicBoolean virtual = new AtomicBoolean();
        CronJobScheduler longJob = scheduler("* * * * * *", "UTC");
        doAnswer(_ -> {
            virtual.set(Thread.currentThread().isVirtual());
            otherRanDuringLongJob.set(otherRan.await(10, TimeUnit.SECONDS));
            longJobDone.countDown();
            return null;
        }).when(longJob).executeScheduled();
        CronJobScheduler other = scheduler("* * * * * *", "UTC");
        doAnswer(_ -> {
            otherRan.countDown();
            return null;
        }).when(other).executeScheduled();

        withMocks(new ApplicationContextRunner(), SchedulerStateService.class)
                .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withUserConfiguration(TriggersOnly.class)
                .withPropertyValues("spring.threads.virtual.enabled=true")
                .withBean("longJobScheduler", CronJobScheduler.class, () -> longJob)
                .withBean("otherJobScheduler", CronJobScheduler.class, () -> other)
                .run(_ -> assertThat(longJobDone.await(20, TimeUnit.SECONDS)).isTrue());

        assertThat(otherRanDuringLongJob).isTrue();
        assertThat(virtual).isTrue();
    }

    private static CronJobScheduler scheduler(String cron, String timezone) {
        CronJobScheduler scheduler = mock(CronJobScheduler.class);
        when(scheduler.getCronExpression()).thenReturn(cron);
        when(scheduler.getTimezone()).thenReturn(timezone);
        return scheduler;
    }

    /** The jobs that have a trigger, matched by their cron expressions: {@link #jobContext} gives each job a different one. */
    private static List<String> scheduledJobs(ApplicationContext context) {
        Map<String, String> jobByCron = context.getBeansOfType(CronJobScheduler.class).values().stream()
                .collect(Collectors.toMap(CronJobScheduler::getCronExpression, CronJobScheduler::getJobName));
        return context.getBean(ScheduledTaskHolder.class).getScheduledTasks().stream()
                .map(ScheduledTask::getTask)
                .map(CronTask.class::cast)
                .map(CronTask::getExpression)
                .map(jobByCron::get)
                .toList();
    }

    private static ApplicationContextRunner jobContext() {
        List<String> keys = jobKeys().toList();
        return withMocks(new ApplicationContextRunner(), AnalysisService.class, ArchiveBackfillService.class, ArchivePromotionService.class,
                BackfillStateService.class, BatchExecutionHistory.class,
                BatchJobLogService.class, CacheProperties.class, CatalogDetailsService.class, CatalogRefreshService.class,
                CatalogThumbnailService.class, ComicAvatarService.class, ComicBackfillService.class, ComicConfigurationService.class,
                DevInstance.class, DevPromotionService.class, ImageMetadataRepository.class, JobOperator.class, JobRepository.class, JsonBatchExecutionTracker.class,
                MetricsArchiveService.class, PlatformTransactionManager.class, RetrievalStatusService.class, SchedulerStateService.class,
                SourceRegistry.class, StartDetectionService.class, StripDownloadService.class, StripTextMigrationService.class,
                ValidationService.class)
                .withBean(Clock.class, Clock::systemUTC)
                .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withUserConfiguration(JobConfigurations.class)
                .withPropertyValues("batch.timezone=America/Toronto")
                .withPropertyValues(keys.stream().map(key -> "batch." + key + ".enabled=true").toArray(String[]::new))
                .withPropertyValues(keys.stream().map(key -> "batch." + key + ".cron=0 " + keys.indexOf(key) + " 6 1 1 ?").toArray(String[]::new));
    }

    private static ApplicationContextRunner withMocks(ApplicationContextRunner runner, Class<?>... types) {
        return Stream.of(types).<Function<ApplicationContextRunner, ApplicationContextRunner>>map(type -> r -> withMock(r, type))
                .reduce(Function.identity(), Function::andThen)
                .apply(runner);
    }

    private static <T> ApplicationContextRunner withMock(ApplicationContextRunner runner, Class<T> type) {
        return runner.withBean(type, () -> mock(type));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @Import(SchedulerTriggers.class)
    static class TriggersOnly {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ComponentScan(basePackageClasses = AvatarBackfillJobConfig.class)
    @Import({SchedulerHealthCheck.class, SchedulerTriggers.class, StartupJobRunner.class})
    static class JobConfigurations {
    }
}
