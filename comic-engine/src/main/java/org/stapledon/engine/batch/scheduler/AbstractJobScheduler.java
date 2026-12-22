package org.stapledon.engine.batch.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Autowired;
import org.stapledon.engine.batch.ManualJobLauncher;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Abstract base class for job schedulers. Provides common functionality for all batch job schedulers using JobOperator.
 *
 * <p>
 * Subclasses must implement {@link #getScheduleType()}, and can override {@link #buildJobParameters(String)}.
 *
 * <p>
 * All schedulers automatically:
 * <ul>
 * <li>Use JobOperator for job execution</li>
 * <li>Log execution start/completion</li>
 * <li>Run manual triggers in the background through {@link ManualJobLauncher}, and scheduled ones on the scheduler thread</li>
 * <li>Handle exceptions gracefully</li>
 * </ul>
 */
@Slf4j
@RequiredArgsConstructor
public abstract class AbstractJobScheduler {

    protected final Job job;
    protected final JobOperator jobOperator;

    // Held from launch until the job ends, on whichever thread it runs
    private final AtomicBoolean running = new AtomicBoolean();

    private ManualJobLauncher manualJobLauncher;

    /**
     * Schedule type for categorization and health checks.
     */
    public enum ScheduleType {
        /**
         * Runs once per day at a scheduled cron time.
         */
        DAILY,
        /**
         * Runs periodically with a fixed delay between executions.
         */
        PERIODIC
    }

    /**
     * Returns the Spring Batch job name this scheduler manages.
     * Must match the {@code @Bean} name in the job configuration.
     */
    public String getJobName() {
        return job.getName();
    }

    /**
     * Returns the scheduling type for this scheduler.
     */
    public abstract ScheduleType getScheduleType();

    /**
     * Builds job parameters for execution. Subclasses can override to add custom parameters.
     */
    protected JobParameters buildJobParameters(String trigger) {
        return buildJobParameters(trigger, Map.of());
    }

    /**
     * Builds job parameters for execution with additional user-supplied parameters.
     */
    protected JobParameters buildJobParameters(String trigger, Map<String, String> extraParams) {
        JobParametersBuilder builder = new JobParametersBuilder()
                .addString("trigger", trigger)
                .addString("runId", Instant.now().toString());
        extraParams.forEach(builder::addString);
        return builder.toJobParameters();
    }

    /**
     * Executes the job with the given trigger source.
     * Returns the execution id, or null when the job failed to start or was already running.
     */
    protected Long runJob(String trigger) {
        return runJob(trigger, Map.of());
    }

    /**
     * Executes the job with the given trigger source and extra parameters. Returns null without launching when a run of this job is already in progress.
     */
    protected Long runJob(String trigger, Map<String, String> extraParams) {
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
    protected Long runJobInBackground(String trigger, Map<String, String> extraParams) {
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

    /**
     * Sets the launcher for background manual runs. Optional: without it, manual runs run on the caller's thread.
     */
    @Autowired(required = false)
    public void setManualJobLauncher(ManualJobLauncher manualJobLauncher) {
        this.manualJobLauncher = manualJobLauncher;
    }

    /**
     * Logs scheduler initialization details. Called by subclasses in their @PostConstruct methods.
     */
    protected void logInitialization(String scheduleDescription) {
        log.info("======== INITIALIZING SCHEDULER: {} ========", getClass().getSimpleName());
        log.info("  Job: {}", getJobName());
        log.info("  Type: {}", getScheduleType());
        log.info("  Schedule: {}", scheduleDescription);
        log.info("{} scheduler initialized", getJobName());
    }
}
