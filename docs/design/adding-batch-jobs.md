# Adding New Batch Jobs

Step-by-step guide for adding a new batch job to ComicCacher using the scheduler framework.

## Overview

The batch job system uses:
- **`DailyJobScheduler`**: For cron-scheduled jobs (once per day with missed execution detection, or at every cron time with `setMultipleRunsPerDay`)
- **`PeriodicJobScheduler`**: For fixed-delay jobs (available but currently unused)
- **`JobOperator`**: Spring Batch 6 API for job execution
- **`JsonBatchExecutionTracker`**: Tracks executions to `batch-executions.json`
- **`SchedulerTriggers`**: Centralized `@Scheduled` methods for all cron triggers
- **`SchedulerStateWiring`**: Injects pause/resume support into all `DailyJobScheduler` beans

## Step-by-Step Guide

### 1. Create the Job Configuration

Create a new file in `comic-engine/src/main/java/org/stapledon/engine/batch/config/`:

```java
@Slf4j
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(name = "batch.my-job.enabled", havingValue = "true", matchIfMissing = true)
public class MyNewJobConfig {

    private final MyService myService;

    @Value("${batch.my-job.cron}")
    private String cronExpression;

    @Value("${batch.timezone}")
    private String timezone;

    /**
     * Scheduler for MyNewJob - runs daily at configured cron time.
     * Triggered by SchedulerTriggers component.
     */
    @Bean
    public DailyJobScheduler myNewJobScheduler(
            @Qualifier("myNewJob") Job myNewJob,
            JobOperator jobOperator,
            JsonBatchExecutionTracker tracker) {
        return new DailyJobScheduler(
                myNewJob,
                cronExpression,
                timezone,
                jobOperator,
                tracker,
                "Human-readable description of what this job does");
    }

    /**
     * Job definition
     */
    @Bean
    public Job myNewJob(
            JobRepository jobRepository,
            @Qualifier("myNewStep") Step myNewStep,
            JsonBatchExecutionTracker jsonBatchExecutionTracker) {

        return new JobBuilder("MyNewJob", jobRepository)
                .listener(jsonBatchExecutionTracker)
                .start(myNewStep)
                .build();
    }

    /**
     * Step definition (tasklet pattern)
     */
    @Bean
    public Step myNewStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager) {

        return new StepBuilder("myNewStep", jobRepository)
                .tasklet((contribution, chunkContext) -> {
                    myService.doWork();
                    return RepeatStatus.FINISHED;
                }, transactionManager)
                .build();
    }
}
```

Key points about the `DailyJobScheduler` constructor:

```java
// Without description
new DailyJobScheduler(job, cronExpression, timezone, jobOperator, executionTracker)

// With description (preferred -- shown in UI)
new DailyJobScheduler(job, cronExpression, timezone, jobOperator, executionTracker, description)

// With description and the parameters a manual run accepts (List<JobParameterDefinition>)
new DailyJobScheduler(job, cronExpression, timezone, jobOperator, executionTracker, description, parameters)
```

The `description` parameter is displayed in the batch jobs UI. Always provide one.

### 2. Add Configuration Properties

Add to `application.properties`:

```properties
# My New Job Configuration
batch.my-job.enabled=true
batch.my-job.cron=0 0 8 * * ?
```

Use `matchIfMissing = true` on the `@ConditionalOnProperty`. Don't ship a job with `enabled=false`: `SchedulerTriggers` needs every scheduler bean, so a job that is off stops the application from starting (see [SchedulerTriggers](batch-jobs.md#schedulertriggers)). A job that should only run in one environment can stay on and skip itself with `setPrecondition`, like `PromoteFromDevJob`.

### 3. Register in KNOWN_JOBS

Add your job name to `BatchJobBaseConfig.KNOWN_JOBS` in `comic-engine/src/main/java/org/stapledon/engine/batch/BatchJobBaseConfig.java`:

```java
public static final Set<String> KNOWN_JOBS = Set.of(
        "AvatarBackfillJob",
        "ComicBackfillJob",
        "ComicDownloadJob",
        "ImageMetadataBackfillJob",
        "MetricsArchiveJob",
        "MyNewJob",                  // <-- Add here
        "PromoteFromDevJob",
        "RetrievalRecordPurgeJob",
        "SourceCatalogJob"
);
```

This set is used by the scheduler health check to detect missing or unexpected schedulers.

If the job needs today's date, inject the application `Clock` and use `LocalDate.now(clock)`; `checkTimeZoneIndependence` fails the build on a zone-less `LocalDate.now()`.

### 4. Add the Job to the Other Lists

- `StartupSummaryLogger` (comic-api) lists each job's schedule in the startup log
- `JOB_LABELS` in `comic-hub/src/components/batch-jobs/job-card.tsx` gives the job its name on the Batch Jobs page

### 5. Add Trigger in SchedulerTriggers

Add a scheduling trigger method in `comic-engine/src/main/java/org/stapledon/engine/batch/scheduler/SchedulerTriggers.java`:

1. Add a constructor parameter:

```java
public SchedulerTriggers(
        // ... existing parameters
        @Qualifier("myNewJobScheduler") DailyJobScheduler myNewJobScheduler) {
    // ... existing assignments
    this.myNewJobScheduler = myNewJobScheduler;
}
```

2. Add the `@Scheduled` method:

```java
@Scheduled(cron = "${batch.my-job.cron}", zone = "${batch.timezone}")
public void triggerMyNewJob() {
    myNewJobScheduler.executeScheduled();
}
```

### 6. SchedulerStateWiring

No action needed. `SchedulerStateWiring` auto-discovers all `DailyJobScheduler` beans via `@Autowired(required = false) List<DailyJobScheduler>` and injects `SchedulerStateService` into each one. Your new scheduler will be automatically wired.

### 7. Startup Makeup Order (Optional)

After a restart, `StartupJobRunner` makes up missed daily runs one at a time, lightest `@CatchUpWeight` first. A scheduler without one weighs 0, and equal weights keep their bean registration order. Most jobs need nothing here. Add a weight to the scheduler's `@Bean` method only when the job's makeup run must come before or after another's, or must not hold up the jobs users see:

```java
@Bean
@CatchUpWeight(-5)  // PromoteFromDevJob is -10, ComicDownloadJob -5; maintenance jobs are 0
public DailyJobScheduler myNewJobScheduler(...) {
```

## Job Patterns

### Tasklet Pattern (Simple)

Use for jobs that perform a single operation. Examples: `MetricsArchiveJob`, `RetrievalRecordPurgeJob`, `AvatarBackfillJob`.

```java
@Bean
public Step myStep(JobRepository jobRepository, PlatformTransactionManager transactionManager) {
    return new StepBuilder("myStep", jobRepository)
            .tasklet((contribution, chunkContext) -> {
                myService.doWork();
                return RepeatStatus.FINISHED;
            }, transactionManager)
            .build();
}
```

### Chunk-Oriented Pattern (Reader/Processor/Writer)

Use for jobs that process items in batches. Examples: `ComicDownloadJob` (chunk size 1), `ComicBackfillJob` (configurable chunk size).

```java
@Bean
public Step myStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
        ItemReader<Input> reader, ItemProcessor<Input, Output> processor, ItemWriter<Output> writer) {
    return new StepBuilder("myStep", jobRepository)
            .<Input, Output>chunk(chunkSize)
            .transactionManager(transactionManager)
            .reader(reader)
            .processor(processor)
            .writer(writer)
            .build();
}
```

Use `@StepScope` on the reader bean if the data source should be evaluated at job run time rather than at startup (see `ComicBackfillJobConfig.backfillTaskReader()`).

## Testing

### Integration Test

Enable the job in `comic-api/src/integration/resources/application-batch-integration.properties` rather than with `@TestPropertySource`, so the batch tests keep sharing one Spring context, and switch it off in `application-integration.properties`. Then create an IT class in `comic-api/src/integration/java/`:

```java
class MyNewJobIT extends AbstractBatchJobIntegrationTest {

    @Autowired
    private JobOperator jobOperator;

    @Autowired
    @Qualifier("myNewJob")
    private Job myNewJob;

    @Test
    void testMyNewJobCompletes() throws Exception {
        JobExecution execution = jobOperator.start(myNewJob,
                new JobParametersBuilder()
                        .addLong("runId", System.currentTimeMillis())
                        .toJobParameters());

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    }
}
```

## Verification

After implementation:

```bash
# Compile
./gradlew :comic-engine:compileJava

# Run unit tests
./gradlew :comic-engine:test

# Run integration tests
./gradlew :comic-api:integrationTest

# Full verification
./gradlew clean testAll

# Runtime health check: DOWN if a scheduler is missing (the details are in the startup log)
curl http://localhost:8888/actuator/health
```

## Checklist

- [ ] Job config class in `comic-engine/.../batch/config/`
- [ ] `@ConditionalOnProperty` on the config class with correct `matchIfMissing`
- [ ] `DailyJobScheduler` bean with description
- [ ] Job bean with `JsonBatchExecutionTracker` listener
- [ ] Job name added to `BatchJobBaseConfig.KNOWN_JOBS`
- [ ] Job added to `StartupSummaryLogger` and comic-hub's `JOB_LABELS`
- [ ] Properties added to `application.properties` (`enabled` + `cron`)
- [ ] Constructor parameter and `@Scheduled` method added to `SchedulerTriggers`
- [ ] `@CatchUpWeight` on the scheduler bean, if its startup makeup run must come before or after another job's
- [ ] Integration test
- [ ] `./gradlew clean testAll` passes
