package org.stapledon.api.resolver;

import org.springframework.batch.core.job.JobExecution;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.stapledon.api.dto.batch.BatchJobDto;
import org.stapledon.api.dto.batch.BatchJobParameterDto;
import org.stapledon.api.dto.batch.BatchJobParameterOptionDto;
import org.stapledon.api.dto.batch.BatchJobParameterType;
import org.stapledon.api.dto.batch.BatchJobSummaryDto;
import org.stapledon.api.dto.batch.BatchSchedulerInfoDto;
import org.stapledon.api.dto.batch.BatchStepDto;
import org.stapledon.api.dto.batch.DailyJobStatsDto;
import org.stapledon.api.dto.payload.MutationPayloads.ToggleJobSchedulerPayload;
import org.stapledon.api.dto.payload.MutationPayloads.TriggerBatchJobPayload;
import org.stapledon.api.dto.payload.UserError;
import org.stapledon.common.util.DateTimeUtils;
import org.stapledon.core.comic.service.RetrievalHealthService.RetrievalHealth;
import org.stapledon.engine.batch.BatchJobBaseConfig;
import org.stapledon.engine.batch.BatchJobMonitoringService;
import org.stapledon.engine.batch.dto.BatchExecutionSummary;
import org.stapledon.engine.batch.dto.BatchStepSummary;
import org.stapledon.engine.batch.logging.BatchJobLogService;
import org.stapledon.engine.batch.scheduler.CronJobScheduler;
import org.stapledon.engine.batch.scheduler.JobParameterDefinition;
import org.stapledon.engine.batch.scheduler.SchedulerStateService;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * GraphQL resolver for batch job queries and mutations.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class BatchJobResolver {

    private final BatchJobMonitoringService monitoringService;
    private final List<CronJobScheduler> schedulers;
    private final SchedulerStateService schedulerStateService;
    private final BatchJobLogService batchJobLogService;
    private final Clock clock;

    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_STARTED = "STARTED";
    private static final String STATUS_STARTING = "STARTING";

    private static final java.util.Comparator<BatchExecutionSummary> BY_START_TIME_DESC = (a, b) -> {
        if (a.getStartTime() == null && b.getStartTime() == null) {
            return 0;
        }
        if (a.getStartTime() == null) {
            return 1;
        }
        if (b.getStartTime() == null) {
            return -1;
        }
        return b.getStartTime().compareTo(a.getStartTime());
    };

    // =========================================================================
    // Queries
    // =========================================================================

    /**
     * Get recent batch job executions across all known jobs.
     */
    @QueryMapping
    @PreAuthorize("hasRole('OPERATOR')")
    public List<BatchJobDto> recentBatchJobs(@Argument int count) {
        log.debug("GraphQL: Getting {} recent batch jobs", count);
        return BatchJobBaseConfig.KNOWN_JOBS.stream()
                .flatMap(jobName -> monitoringService.getRecentJobExecutions(jobName, count).stream())
                .sorted(BY_START_TIME_DESC)
                .limit(count)
                .map(this::mapSummary)
                .toList();
    }

    /**
     * Get batch jobs within a date range across all known jobs.
     */
    @QueryMapping
    @PreAuthorize("hasRole('OPERATOR')")
    public List<BatchJobDto> batchJobsByDateRange(@Argument LocalDate startDate, @Argument LocalDate endDate) {
        log.debug("GraphQL: Getting batch jobs from {} to {}", startDate, endDate);
        return BatchJobBaseConfig.KNOWN_JOBS.stream()
                .flatMap(jobName -> monitoringService.getJobExecutionsForDateRange(jobName, startDate, endDate).stream())
                .sorted(BY_START_TIME_DESC)
                .map(this::mapSummary)
                .toList();
    }

    /**
     * Get a specific batch job execution by ID.
     */
    @QueryMapping
    @PreAuthorize("hasRole('OPERATOR')")
    public BatchJobDto batchJob(@Argument int executionId) {
        log.debug("GraphQL: Getting batch job execution {}", executionId);
        return monitoringService.getLiveExecution(executionId).map(this::mapJobExecution)
                .or(() -> monitoringService.getExecutionSummary(executionId).map(this::mapSummary))
                .orElse(null);
    }

    /**
     * The latest daily download run on the retrieval-status page, mapped like the other batch job queries.
     */
    @SchemaMapping(typeName = "RetrievalHealth", field = "lastRun")
    public BatchJobDto lastRun(RetrievalHealth health) {
        return health.lastRun() != null ? mapSummary(health.lastRun()) : null;
    }

    /**
     * Get summary statistics for batch jobs over a number of days.
     */
    @QueryMapping
    @PreAuthorize("hasRole('OPERATOR')")
    public BatchJobSummaryDto batchJobSummary(@Argument int days) {
        log.debug("GraphQL: Getting batch job summary for {} days", days);
        LocalDate endDate = LocalDate.now(clock);
        LocalDate startDate = endDate.minusDays(days - 1);

        List<BatchExecutionSummary> allExecutions = BatchJobBaseConfig.KNOWN_JOBS.stream()
                .flatMap(jobName -> monitoringService.getJobExecutionsForDateRange(jobName, startDate, endDate).stream())
                .toList();

        int total = allExecutions.size();
        int success = (int) allExecutions.stream()
                .filter(e -> STATUS_COMPLETED.equals(e.getStatus())).count();
        int failure = (int) allExecutions.stream()
                .filter(e -> STATUS_FAILED.equals(e.getStatus())).count();
        int running = (int) allExecutions.stream()
                .filter(e -> STATUS_STARTED.equals(e.getStatus()) || STATUS_STARTING.equals(e.getStatus())).count();

        OptionalDouble avgOpt = allExecutions.stream()
                .filter(e -> e.getStartTime() != null && e.getEndTime() != null)
                .mapToLong(e -> Duration.between(e.getStartTime(), e.getEndTime()).toMillis())
                .average();
        Double averageDurationMs = avgOpt.isPresent() ? avgOpt.getAsDouble() : null;

        int totalItemsProcessed = allExecutions.stream()
                .filter(e -> e.getSteps() != null)
                .flatMap(e -> e.getSteps().stream())
                .mapToInt(BatchStepSummary::readCount)
                .sum();

        Map<LocalDate, List<BatchExecutionSummary>> byDate = allExecutions.stream()
                .filter(e -> e.getStartTime() != null)
                .collect(Collectors.groupingBy(e -> e.getStartTime().toLocalDate()));

        List<DailyJobStatsDto> dailyBreakdown = byDate.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new DailyJobStatsDto(
                        entry.getKey(),
                        entry.getValue().size(),
                        (int) entry.getValue().stream().filter(e -> STATUS_COMPLETED.equals(e.getStatus())).count(),
                        (int) entry.getValue().stream().filter(e -> STATUS_FAILED.equals(e.getStatus())).count()))
                .toList();

        return new BatchJobSummaryDto(days, total, success, failure, running, averageDurationMs, totalItemsProcessed, dailyBreakdown);
    }

    /**
     * Get scheduler info for all batch jobs, including runtime pause state.
     */
    @QueryMapping
    @PreAuthorize("hasRole('OPERATOR')")
    public List<BatchSchedulerInfoDto> batchSchedulers() {
        log.debug("GraphQL: Getting batch scheduler info");
        return schedulers.stream()
                .map(this::mapSchedulerInfo)
                .toList();
    }

    /**
     * Get the execution log for a specific batch job run.
     */
    @QueryMapping
    @PreAuthorize("hasRole('OPERATOR')")
    public String batchJobLog(@Argument int executionId, @Argument String jobName) {
        log.debug("GraphQL: Getting log for {} execution {}", jobName, executionId);
        return monitoringService.getExecutionSummary(executionId)
                .map(BatchExecutionSummary::getLogFileName)
                .flatMap(logFileName -> batchJobLogService.getExecutionLog(jobName, logFileName))
                .orElse(null);
    }

    // =========================================================================
    // Mutations
    // =========================================================================

    /**
     * Trigger a batch job for comic retrieval.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public TriggerBatchJobPayload triggerBatchJob() {
        return triggerJob("ComicDownloadJob", null);
    }

    /**
     * Trigger a backfill job to retrieve missing comics.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public TriggerBatchJobPayload triggerBackfillJob() {
        return triggerJob("ComicBackfillJob", null);
    }

    /**
     * Trigger any batch job by name, with optional parameters.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    @SuppressWarnings("unchecked")
    public TriggerBatchJobPayload triggerJob(@Argument String jobName, @Argument Map<String, Object> parameters) {
        log.info("AUDIT job trigger requested: job={}, parameters={}", jobName, parameters);

        Optional<CronJobScheduler> schedulerOpt = schedulers.stream()
                .filter(s -> s.getJobName().equals(jobName))
                .findFirst();

        if (schedulerOpt.isEmpty()) {
            return new TriggerBatchJobPayload(null, List.of(notAvailable(jobName)));
        }

        if (isRunning(jobName)) {
            return new TriggerBatchJobPayload(null, List.of(new UserError(jobName + " is already running. Try again when it has finished.", "jobName", null)));
        }

        try {
            Map<String, String> stringParams = new HashMap<>();
            if (parameters != null) {
                parameters.forEach((key, value) -> {
                    if (value != null) {
                        stringParams.put(key, String.valueOf(value));
                    }
                });
            }

            Long executionId = schedulerOpt.get().triggerManually(stringParams);
            if (executionId == null) {
                log.warn("Manual trigger of {} did not start a run (already running, or the launch failed: see the scheduler log above)", jobName);
                return new TriggerBatchJobPayload(null, List.of(new UserError("Failed to start job " + jobName, "jobName", null)));
            }
            JobExecution execution = monitoringService.getJobExecution(executionId);
            return new TriggerBatchJobPayload(mapJobExecution(execution), List.of());
        } catch (Exception e) {
            log.error("Error triggering {}: {}", jobName, e.getMessage(), e);
            return new TriggerBatchJobPayload(null, List.of(new UserError(e.getMessage(), "jobName", null)));
        }
    }

    private static UserError notAvailable(String jobName) {
        String message = BatchJobBaseConfig.KNOWN_JOBS.contains(jobName) ? "Job not available (disabled in configuration)" : "There is no job named " + jobName;
        return new UserError(message, "jobName", null);
    }

    /**
     * True while a run of this job is in progress.
     */
    boolean isRunning(String jobName) {
        return schedulers.stream().anyMatch(scheduler -> scheduler.getJobName().equals(jobName) && scheduler.isRunning());
    }

    /**
     * Pause or resume a batch job scheduler.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ToggleJobSchedulerPayload toggleJobScheduler(@Argument String jobName, @Argument boolean paused) {
        Optional<CronJobScheduler> schedulerOpt = schedulers.stream()
                .filter(s -> s.getJobName().equals(jobName))
                .findFirst();

        if (schedulerOpt.isEmpty()) {
            return new ToggleJobSchedulerPayload(null, List.of(notAvailable(jobName)));
        }

        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        schedulerStateService.setPaused(jobName, paused, username);
        log.info("AUDIT job scheduler changed: job={}, paused={}", jobName, paused);

        return new ToggleJobSchedulerPayload(mapSchedulerInfo(schedulerOpt.get()), List.of());
    }

    // =========================================================================
    // Mapping Helpers
    // =========================================================================

    /**
     * Map a persisted BatchExecutionSummary to the GraphQL BatchJobDto.
     */
    private BatchJobDto mapSummary(BatchExecutionSummary summary) {
        Double durationMs = null;
        if (summary.getStartTime() != null && summary.getEndTime() != null) {
            durationMs = (double) Duration.between(summary.getStartTime(), summary.getEndTime()).toMillis();
        }

        List<BatchStepDto> steps = List.of();
        if (summary.getSteps() != null) {
            steps = summary.getSteps().stream()
                    .map(step -> new BatchStepDto(
                            step.stepName(),
                            step.status(),
                            step.readCount(),
                            step.writeCount(),
                            step.filterCount(),
                            step.skipCount(),
                            step.commitCount(),
                            step.rollbackCount(),
                            step.startTime(),
                            step.endTime()))
                    .toList();
        }

        return new BatchJobDto(
                summary.getExecutionId() != null ? summary.getExecutionId() : 0L,
                summary.getJobName(),
                summary.getStatus(),
                summary.getStartTime(),
                summary.getEndTime(),
                durationMs,
                summary.getExitCode(),
                summary.getExitMessage(),
                summary.getParameters() != null ? summary.getParameters() : Map.of(),
                steps);
    }

    /**
     * Map a live JobExecution (from H2) to the GraphQL BatchJobDto. Used for runs since the last restart. A run still waiting for its thread has no start
     * time yet, so its creation time stands in: {@code startTime} is non-null in the schema.
     */
    private BatchJobDto mapJobExecution(JobExecution execution) {
        Double durationMs = null;
        if (execution.getStartTime() != null && execution.getEndTime() != null) {
            durationMs = (double) Duration.between(execution.getStartTime(), execution.getEndTime()).toMillis();
        }

        Map<String, Object> params = new HashMap<>();
        execution.getJobParameters().parameters()
                .forEach(p -> params.put(p.name(), p.value()));

        List<BatchStepDto> steps = execution.getStepExecutions().stream()
                .map(step -> new BatchStepDto(
                        step.getStepName(),
                        step.getStatus().name(),
                        (int) step.getReadCount(),
                        (int) step.getWriteCount(),
                        (int) step.getFilterCount(),
                        (int) step.getSkipCount(),
                        (int) step.getCommitCount(),
                        (int) step.getRollbackCount(),
                        toOffset(step.getStartTime()),
                        toOffset(step.getEndTime())))
                .toList();

        return new BatchJobDto(
                monitoringService.getStableExecutionId(execution.getId()),
                execution.getJobInstance().getJobName(),
                execution.getStatus().name(),
                toOffset(Optional.ofNullable(execution.getStartTime()).orElse(execution.getCreateTime())),
                toOffset(execution.getEndTime()),
                durationMs,
                execution.getExitStatus().getExitCode(),
                execution.getExitStatus().getExitDescription(),
                params,
                steps);
    }

    private OffsetDateTime toOffset(java.time.LocalDateTime ldt) {
        return DateTimeUtils.toOffset(ldt, clock.getZone());
    }

    private BatchSchedulerInfoDto mapSchedulerInfo(CronJobScheduler scheduler) {
        String jobName = scheduler.getJobName();
        boolean paused = schedulerStateService.isPaused(jobName);
        var stateOpt = schedulerStateService.getState(jobName);

        OffsetDateTime nextRunTime = computeNextRunTime(scheduler);
        OffsetDateTime lastToggled = stateOpt
                .map(SchedulerStateService.SchedulerState::lastToggled)
                .orElse(null);

        List<BatchJobParameterDto> availableParameters = scheduler.getParameterDefinitions().stream()
                .map(this::mapParameterDefinition)
                .toList();

        return new BatchSchedulerInfoDto(
                jobName,
                scheduler.getCronExpression(),
                scheduler.getDescription(),
                scheduler.getTimezone(),
                nextRunTime,
                true,
                paused,
                lastToggled,
                stateOpt.map(SchedulerStateService.SchedulerState::toggledBy).orElse(null),
                availableParameters);
    }

    private BatchJobParameterDto mapParameterDefinition(JobParameterDefinition def) {
        List<BatchJobParameterOptionDto> options = Optional.ofNullable(def.options())
                .map(opts -> opts.stream()
                        .map(o -> new BatchJobParameterOptionDto(o.value(), o.label()))
                        .toList())
                .orElse(null);

        return new BatchJobParameterDto(
                def.name(),
                def.label(),
                BatchJobParameterType.valueOf(def.type()),
                def.required(),
                def.defaultValue(),
                options);
    }

    private OffsetDateTime computeNextRunTime(CronJobScheduler scheduler) {
        try {
            CronExpression cron = CronExpression.parse(scheduler.getCronExpression());
            return Optional.ofNullable(cron.next(ZonedDateTime.now(ZoneId.of(scheduler.getTimezone()))))
                    .map(ZonedDateTime::toOffsetDateTime)
                    .orElse(null);
        } catch (Exception e) {
            log.error("Failed to compute next run time for {} from cron '{}'", scheduler.getJobName(), scheduler.getCronExpression(), e);
            return null;
        }
    }
}
