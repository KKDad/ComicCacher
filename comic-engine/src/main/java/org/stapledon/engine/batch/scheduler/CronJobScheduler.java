package org.stapledon.engine.batch.scheduler;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.support.CronExpression;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.stapledon.engine.batch.BatchExecutionHistory;
import org.stapledon.engine.batch.ManualJobLauncher;

/**
 * Runs one batch job on a cron schedule, by default once per day, and on demand. {@link SchedulerTriggers} registers the cron trigger of every bean of this type.
 *
 * <p>
 * Features:
 * <ul>
 * <li>Cron-based scheduling with timezone support</li>
 * <li>Missed execution detection on startup using batch-executions.json</li>
 * <li>Automatic job execution if missed scheduled time</li>
 * <li>One run of the job at a time: a trigger that arrives during a run is not launched</li>
 * <li>Manual triggers run in the background through {@link ManualJobLauncher}, scheduled ones on the scheduler thread</li>
 * <li>Optionally, a run at every cron time ({@link #setMultipleRunsPerDay}) and a precondition that skips runs with nothing to do ({@link #setPrecondition})</li>
 * </ul>
 *
 * <p>
 * Usage: Configure as a Spring bean in job configuration classes:
 *
 * <pre>
 * &#64;Bean
 * public CronJobScheduler myJobScheduler(&#64;Qualifier("myJob") Job myJob, JobOperator operator, BatchExecutionHistory history,
 *         &#64;Value("${batch.my-job.cron}") String cron, &#64;Value("${batch.timezone}") String timezone) {
 *     return new CronJobScheduler(myJob, cron, timezone, operator, history);
 * }
 * </pre>
 */
@Slf4j
public class CronJobScheduler {

    private final Job job;
    private final JobOperator jobOperator;
    private final String cronExpression;
    private final String description;
    private final BatchExecutionHistory executionHistory;
    private final List<JobParameterDefinition> parameterDefinitions;
    private final String timezone;
    // Held from launch until the job ends, on whichever thread it runs
    private final AtomicBoolean running = new AtomicBoolean();

    private ManualJobLauncher manualJobLauncher;
    private SchedulerStateService schedulerStateService;
    private boolean multipleRunsPerDay;
    private BooleanSupplier precondition;
    private String preconditionSkipMessage;

    /**
     * Creates a new CronJobScheduler without a description.
     */
    public CronJobScheduler(Job job, String cronExpression, String timezone, JobOperator jobOperator, BatchExecutionHistory executionHistory) {
        this(job, cronExpression, timezone, jobOperator, executionHistory, null, List.of());
    }

    /**
     * Creates a new CronJobScheduler with a description.
     */
    public CronJobScheduler(Job job, String cronExpression, String timezone, JobOperator jobOperator, BatchExecutionHistory executionHistory, String description) {
        this(job, cronExpression, timezone, jobOperator, executionHistory, description, List.of());
    }

    /**
     * Creates a new CronJobScheduler with a description and parameter definitions.
     */
    public CronJobScheduler(Job job, String cronExpression, String timezone, JobOperator jobOperator, BatchExecutionHistory executionHistory, String description,
            List<JobParameterDefinition> parameterDefinitions) {
        this.job = job;
        this.jobOperator = jobOperator;
        this.cronExpression = cronExpression;
        this.timezone = timezone;
        this.executionHistory = executionHistory;
        this.description = description;
        this.parameterDefinitions = parameterDefinitions;
    }

    /**
     * Sets the scheduler state service for runtime pause/resume support.
     */
    @Autowired
    public void setSchedulerStateService(SchedulerStateService schedulerStateService) {
        this.schedulerStateService = schedulerStateService;
    }

    /**
     * Sets the launcher for background manual runs. Optional: without it, manual runs run on the caller's thread.
     */
    @Autowired(required = false)
    public void setManualJobLauncher(ManualJobLauncher manualJobLauncher) {
        this.manualJobLauncher = manualJobLauncher;
    }

    /**
     * Lets the job run at every cron time instead of once a day. Such jobs also get no catch-up run at startup: the next cron time picks up the work.
     */
    public void setMultipleRunsPerDay(boolean multipleRunsPerDay) {
        this.multipleRunsPerDay = multipleRunsPerDay;
    }

    /**
     * Sets a cheap check made before each scheduled run and startup makeup run. When it returns false the run is skipped (nothing launched,
     * nothing recorded) and {@code skipMessage} is logged. Manual triggers ignore it.
     */
    public void setPrecondition(BooleanSupplier precondition, String skipMessage) {
        this.precondition = precondition;
        this.preconditionSkipMessage = skipMessage;
    }

    /**
     * Logs the schedule. Missed runs are made up later, by {@link StartupJobRunner} once the application is ready.
     */
    @PostConstruct
    public void init() {
        String nextRun = Optional.ofNullable(getNextScheduledTime(ZonedDateTime.now(ZoneId.of(timezone))))
                .map(next -> next.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .orElse("none");
        log.info("{} scheduled: cron {} ({}), next run {}", getJobName(), cronExpression, timezone, nextRun);
    }

    /**
     * Scheduled execution method - called by {@link SchedulerTriggers}. Checks pause state and duplicate execution before running.
     */
    public void executeScheduled() {
        if (isPaused()) {
            log.info("{} is paused, skipping scheduled execution", getJobName());
            return;
        }

        if (!multipleRunsPerDay && executionHistory.hasJobRunToday(getJobName())) {
            log.info("{} already ran today, skipping scheduled execution", getJobName());
            return;
        }

        if (!preconditionMet("scheduled execution")) {
            return;
        }

        log.info("Starting scheduled execution of {}", getJobName());
        runJob("SCHEDULED", Map.of());
    }

    /**
     * Manually triggers the job (e.g., via API) in the background.
     * Returns the execution id, or null when it didn't start.
     */
    public Long triggerManually() {
        return runJobInBackground("MANUAL", Map.of());
    }

    /**
     * Manually triggers the job with extra parameters (e.g., via API) in the background.
     */
    public Long triggerManually(Map<String, String> parameters) {
        return runJobInBackground("MANUAL", parameters);
    }

    /**
     * True while a run of this job is in progress, however it was started.
     */
    public boolean isRunning() {
        return running.get();
    }

    /**
     * Checks if the job missed its scheduled execution time and runs if needed. Called by StartupJobRunner after ApplicationReadyEvent ensures all beans are ready.
     */
    public void runMissedExecutionIfNeeded() {
        if (isPaused()) {
            log.info("{} is paused, no makeup run", getJobName());
            return;
        }

        if (multipleRunsPerDay) {
            log.info("{} runs several times a day, no makeup run needed", getJobName());
            return;
        }

        if (executionHistory.hasJobRunToday(getJobName())) {
            log.info("{} has already run today, no makeup run needed", getJobName());
            return;
        }

        // Check if we're past the scheduled time for today
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of(timezone));
        ZonedDateTime todayScheduledTime = getNextScheduledTime(now.minusDays(1));

        if (todayScheduledTime != null && now.isAfter(todayScheduledTime) && preconditionMet("makeup run")) {
            log.warn("{} missed scheduled time ({}), running now", getJobName(), todayScheduledTime.format(DateTimeFormatter.ofPattern("HH:mm:ss")));
            runJob("STARTUP_MAKEUP", Map.of());
        }
    }

    /**
     * Executes the job with the given trigger source and extra parameters. Returns null without launching when a run of this job is already in progress.
     */
    private Long runJob(String trigger, Map<String, String> extraParams) {
        if (!running.compareAndSet(false, true)) {
            log.warn("{} is already running, not launching another run (triggered by: {})", getJobName(), trigger);
            return null;
        }
        log.info("Launching {} (triggered by: {}, params: {})", getJobName(), trigger, extraParams);

        try {
            JobParameters parameters = buildJobParameters(trigger, extraParams);
            JobExecution execution = jobOperator.start(job, parameters);
            Long executionId = execution.getId();
            // jobOperator.start runs the job synchronously, so the execution has finished here
            log.info("{} execution {} ended: {} (exit code {})", getJobName(), executionId, execution.getStatus(),
                    execution.getExitStatus().getExitCode());
            return executionId;
        } catch (Exception e) {
            log.error("Failed to launch {}", getJobName(), e);
            return null;
        } finally {
            running.set(false);
        }
    }

    /**
     * Starts the job in the background and returns its execution ID at once, so a manual trigger doesn't wait for the run. Falls back to
     * {@link #runJob(String, Map)} without a {@link ManualJobLauncher} (unit tests). Returns null without launching when a run of this job is
     * already in progress.
     */
    private Long runJobInBackground(String trigger, Map<String, String> extraParams) {
        if (manualJobLauncher == null) {
            return runJob(trigger, extraParams);
        }
        if (!running.compareAndSet(false, true)) {
            log.warn("{} is already running, not launching another run (triggered by: {})", getJobName(), trigger);
            return null;
        }
        log.info("Launching {} in the background (triggered by: {}, params: {})", getJobName(), trigger, extraParams);

        // Released once, whether the run ends, can't be queued or fails to start
        AtomicBoolean released = new AtomicBoolean();
        Runnable release = () -> {
            if (released.compareAndSet(false, true)) {
                running.set(false);
            }
        };
        try {
            JobExecution execution = manualJobLauncher.start(job, buildJobParameters(trigger, extraParams), release);
            log.info("{} execution {} started in the background: {}", getJobName(), execution.getId(), execution.getStatus());
            return execution.getId();
        } catch (Exception e) {
            log.error("Failed to launch {}", getJobName(), e);
            release.run();
            return null;
        }
    }

    private JobParameters buildJobParameters(String trigger, Map<String, String> extraParams) {
        JobParametersBuilder builder = new JobParametersBuilder()
                .addString("trigger", trigger)
                .addString("runId", Instant.now().toString());
        extraParams.forEach(builder::addString);
        return builder.toJobParameters();
    }

    private boolean isPaused() {
        return schedulerStateService != null && schedulerStateService.isPaused(getJobName());
    }

    private boolean preconditionMet(String skipped) {
        if (precondition == null) {
            return true;
        }
        try {
            if (precondition.getAsBoolean()) {
                return true;
            }
            log.info("{}: {}, skipping {}", getJobName(), preconditionSkipMessage, skipped);
            return false;
        } catch (Exception e) {
            // A broken check shouldn't stop the job for good; run it and let the job report problems
            log.warn("{} precondition check failed, running anyway: {}", getJobName(), e.getMessage(), e);
            return true;
        }
    }

    /**
     * Calculates the next scheduled execution time.
     */
    private ZonedDateTime getNextScheduledTime(ZonedDateTime from) {
        try {
            CronExpression cron = CronExpression.parse(cronExpression);
            return cron.next(from);
        } catch (Exception e) {
            log.error("Failed to parse cron expression '{}' for {}", cronExpression, getJobName(), e);
            return null;
        }
    }

    /**
     * Returns the Spring Batch job name this scheduler manages.
     */
    public String getJobName() {
        return job.getName();
    }

    /**
     * Returns the cron expression used for scheduling.
     */
    public String getCronExpression() {
        return cronExpression;
    }

    /**
     * Returns the user-facing description of this job.
     */
    public String getDescription() {
        return description;
    }

    /**
     * Returns the parameter definitions this job accepts for manual triggers.
     */
    public List<JobParameterDefinition> getParameterDefinitions() {
        return parameterDefinitions;
    }

    /**
     * Returns the timezone used for cron evaluation.
     */
    public String getTimezone() {
        return timezone;
    }
}
