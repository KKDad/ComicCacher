package org.stapledon.engine.batch.scheduler;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.scheduling.support.CronExpression;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.stapledon.engine.batch.JsonBatchExecutionTracker;

/**
 * Scheduler for batch jobs that run on a cron schedule, by default once per day.
 *
 * <p>
 * Features:
 * <ul>
 * <li>Cron-based scheduling with timezone support</li>
 * <li>Missed execution detection on startup using batch-executions.json</li>
 * <li>Automatic job execution if missed scheduled time</li>
 * <li>Optionally, a run at every cron time ({@link #setMultipleRunsPerDay}) and a precondition that skips runs with nothing to do ({@link #setPrecondition})</li>
 * </ul>
 *
 * <p>
 * Usage: Configure as a Spring bean in job configuration classes:
 *
 * <pre>
 * &#64;Bean
 * public DailyJobScheduler myJobScheduler(&#64;Qualifier("myJob") Job myJob, JobOperator operator, JsonBatchExecutionTracker tracker,
 *         &#64;Value("${batch.my-job.cron}") String cron, &#64;Value("${batch.timezone}") String timezone) {
 *     return new DailyJobScheduler(myJob, cron, timezone, operator, tracker);
 * }
 * </pre>
 */
@Slf4j
public class DailyJobScheduler extends AbstractJobScheduler {

    private final String cronExpression;
    private final String description;
    private final JsonBatchExecutionTracker executionTracker;
    private final List<JobParameterDefinition> parameterDefinitions;
    private final String timezone;
    private SchedulerStateService schedulerStateService;
    private boolean multipleRunsPerDay;
    private BooleanSupplier precondition;
    private String preconditionSkipMessage;

    /**
     * Creates a new DailyJobScheduler without a description.
     */
    public DailyJobScheduler(Job job, String cronExpression, String timezone, JobOperator jobOperator, JsonBatchExecutionTracker executionTracker) {
        this(job, cronExpression, timezone, jobOperator, executionTracker, null, List.of());
    }

    /**
     * Creates a new DailyJobScheduler with a description.
     */
    public DailyJobScheduler(Job job, String cronExpression, String timezone, JobOperator jobOperator, JsonBatchExecutionTracker executionTracker, String description) {
        this(job, cronExpression, timezone, jobOperator, executionTracker, description, List.of());
    }

    /**
     * Creates a new DailyJobScheduler with a description and parameter definitions.
     */
    public DailyJobScheduler(Job job, String cronExpression, String timezone, JobOperator jobOperator, JsonBatchExecutionTracker executionTracker, String description,
            List<JobParameterDefinition> parameterDefinitions) {
        super(job, jobOperator);
        this.cronExpression = cronExpression;
        this.timezone = timezone;
        this.executionTracker = executionTracker;
        this.description = description;
        this.parameterDefinitions = parameterDefinitions;
    }

    /**
     * Sets the scheduler state service for runtime pause/resume support.
     */
    public void setSchedulerStateService(SchedulerStateService schedulerStateService) {
        this.schedulerStateService = schedulerStateService;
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

    @Override
    public ScheduleType getScheduleType() {
        return ScheduleType.DAILY;
    }

    /**
     * Initializes the scheduler with logging. Note: Missed execution checks are handled by StartupJobRunner after ApplicationReadyEvent to ensure all dependencies are ready.
     */
    @PostConstruct
    public void init() {
        logInitializationWithNextRun();
    }

    /**
     * Scheduled execution method - called by {@link SchedulerTriggers}. Checks pause state and duplicate execution before running.
     */
    public void executeScheduled() {
        if (isPaused()) {
            log.info("{} is paused, skipping scheduled execution", getJobName());
            return;
        }

        if (!multipleRunsPerDay && executionTracker.hasJobRunToday(getJobName())) {
            log.info("{} already ran today, skipping scheduled execution", getJobName());
            return;
        }

        if (!preconditionMet("scheduled execution")) {
            return;
        }

        log.info("Starting scheduled execution of {}", getJobName());
        runJob("SCHEDULED");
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

        if (executionTracker.hasJobRunToday(getJobName())) {
            log.info("{} has already run today, no makeup run needed", getJobName());
            return;
        }

        // Check if we're past the scheduled time for today
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of(timezone));
        ZonedDateTime todayScheduledTime = getNextScheduledTime(now.minusDays(1));

        if (todayScheduledTime != null && now.isAfter(todayScheduledTime) && preconditionMet("makeup run")) {
            log.warn("{} missed scheduled time ({}), running now", getJobName(), todayScheduledTime.format(DateTimeFormatter.ofPattern("HH:mm:ss")));
            runJob("STARTUP_MAKEUP");
        }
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
     * Logs initialization with next scheduled run time.
     */
    private void logInitializationWithNextRun() {
        try {
            ZonedDateTime nextRun = getNextScheduledTime(ZonedDateTime.now(ZoneId.of(timezone)));
            log.info("======== INITIALIZING SCHEDULER: {} ========", getClass().getSimpleName());
            log.info("  Job: {}", getJobName());
            log.info("  Type: {}", getScheduleType());
            log.info("  Cron: {} ({})", cronExpression, timezone);
            if (nextRun != null) {
                log.info("{} scheduler initialized - next run: {} ({})", getJobName(), nextRun.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), nextRun.getZone());
            }
        } catch (Exception e) {
            log.error("======== FAILED TO INITIALIZE SCHEDULER: {} ========", getClass().getSimpleName(), e);
            throw new IllegalStateException("Failed to initialize " + getJobName() + " scheduler", e);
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
