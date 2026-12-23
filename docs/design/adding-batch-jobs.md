# Adding New Batch Jobs

Step-by-step guide for adding a new batch job to ComicCacher using the scheduler framework.

## Overview

The batch job system uses:
- **`CronJobScheduler`**: For cron-scheduled jobs (once per day with missed execution detection, or at every cron time with `setMultipleRunsPerDay`)
- **`JobOperator`**: Spring Batch 6 API for job execution
- **`JsonBatchExecutionTracker`**: The listener each job registers. Sets the log context and records each run
- **`BatchExecutionHistory`**: The runs in `batch-executions.json`; schedulers ask it whether the job already ran today
- **`SchedulerTriggers`**: Registers a cron trigger for every `CronJobScheduler` bean
- **`SchedulerStateService`**: Pause/resume state, injected into every `CronJobScheduler` bean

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
     */
    @Bean
    public CronJobScheduler myNewJobScheduler(
            @Qualifier("myNewJob") Job myNewJob,
            JobOperator jobOperator,
            BatchExecutionHistory history) {
        return new CronJobScheduler(
                myNewJob,
                cronExpression,
                timezone,
                jobOperator,
                history,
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

Key points about the `CronJobScheduler` constructor:

```java
// Without description
new CronJobScheduler(job, cronExpression, timezone, jobOperator, executionTracker)

// With description (preferred -- shown in UI)
new CronJobScheduler(job, cronExpression, timezone, jobOperator, executionTracker, description)

// With description and the parameters a manual run accepts (List<JobParameterDefinition>)
new CronJobScheduler(job, cronExpression, timezone, jobOperator, executionTracker, description, parameters)
```

The `description` parameter is displayed in the batch jobs UI. Always provide one.

### 2. Add Configuration Properties

Add to `application.properties`:

```properties
# My New Job Configuration
batch.my-job.enabled=true
batch.my-job.cron=0 0 8 * * ?
```

Use `matchIfMissing = true` on the `@ConditionalOnProperty`. `enabled=false` removes the job and its trigger without affecting the other jobs (see [SchedulerTriggers](batch-jobs.md#schedulertriggers)). A job that should only run where something is configured can also stay on and skip itself with `setPrecondition`, like `PromoteFromDevJob`: it is then still listed on the Batch Jobs page.

### 3. Register in KNOWN_JOBS

Add your job name to `BatchJobBaseConfig.KNOWN_JOBS` in `comic-engine/src/main/java/org/stapledon/engine/batch/BatchJobBaseConfig.java`:

```java
public static final Set<String> KNOWN_JOBS = Set.of(
        "ArchiveBackfillJob",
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

The set names the jobs even when they are switched off, so their history is kept and listed and the startup log shows them. `SchedulerTriggersTest` starts every job configuration and fails when a job is missing from the set; add the job's `batch.<key>` to its `JOBS` map, and any service the configuration needs to its mocks.

If the job needs today's date, inject the application `Clock` and use `LocalDate.now(clock)`; `checkTimeZoneIndependence` fails the build on a zone-less `LocalDate.now()`.

### 4. Name the Job in Comics Hub

`JOB_LABELS` in `comic-hub/src/components/batch-jobs/job-card.tsx` gives the job its name on the Batch Jobs page.

The rest needs no action: the cron trigger, pause/resume, the health check and the startup summary all find the `CronJobScheduler` bean themselves.

### 5. Startup Makeup Order (Optional)

After a restart, `StartupJobRunner` makes up missed daily runs one at a time, lightest `@CatchUpWeight` first. A scheduler without one weighs 0, and equal weights keep their bean registration order. Most jobs need nothing here. Add a weight to the scheduler's `@Bean` method only when the job's makeup run must come before or after another's, or must not hold up the jobs users see:

```java
@Bean
@CatchUpWeight(-5)  // PromoteFromDevJob is -10, ComicDownloadJob -5; maintenance jobs are 0
public CronJobScheduler myNewJobScheduler(...) {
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

# Runtime health check: DOWN if a job has no scheduler (the startup log names it)
curl http://localhost:8888/actuator/health
```

## Checklist

- [ ] Job config class in `comic-engine/.../batch/config/`
- [ ] `@ConditionalOnProperty` on the config class with correct `matchIfMissing`
- [ ] `CronJobScheduler` bean with description
- [ ] Job bean with `JsonBatchExecutionTracker` listener
- [ ] Job name added to `BatchJobBaseConfig.KNOWN_JOBS`
- [ ] Job added to `SchedulerTriggersTest`
- [ ] Job added to comic-hub's `JOB_LABELS`
- [ ] Properties added to `application.properties` (`enabled` + `cron`)
- [ ] `@CatchUpWeight` on the scheduler bean, if its startup makeup run must come before or after another job's
- [ ] Integration test
- [ ] `./gradlew clean testAll` passes
