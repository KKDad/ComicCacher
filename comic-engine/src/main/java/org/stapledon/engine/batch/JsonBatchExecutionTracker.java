package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.MDC;
import org.stapledon.common.util.DateTimeUtils;
import org.stapledon.engine.batch.dto.BatchExecutionSummary;
import org.stapledon.engine.batch.dto.BatchStepSummary;

/**
 * The listener every batch job registers: sets the log context that gives each run its own log file, logs the start and end banners, and records the
 * run in {@link BatchExecutionHistory}.
 *
 * <p>Spring Batch returns {@link LocalDateTime} from {@code JobExecution} and
 * {@code StepExecution}, recorded in the JVM's default zone. Those
 * values are converted to {@link OffsetDateTime} in {@code batch.timezone} at this
 * boundary (see {@link DateTimeUtils#toOffset}) so persisted data carries an explicit offset.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JsonBatchExecutionTracker extends LoggingJobExecutionListener implements JobExecutionListener {

    private static final String MDC_EXECUTION_ID = "batchJobExecutionId";
    private static final String MDC_JOB_NAME = "batchJobName";
    private static final String MDC_LOG_PATH = "batchLogPath";

    private final BatchExecutionHistory history;
    private final Clock clock;

    @Override
    public void beforeJob(JobExecution jobExecution) {
        // Set MDC before super.beforeJob() so the start banner is captured in the per-execution log file
        MDC.put(MDC_EXECUTION_ID, String.valueOf(jobExecution.getId()));
        MDC.put(MDC_JOB_NAME, jobExecution.getJobInstance().getJobName());
        String jobName = jobExecution.getJobInstance().getJobName();
        String date = LocalDate.now(clock).format(DateTimeFormatter.BASIC_ISO_DATE);
        String shortHash = UUID.randomUUID().toString().substring(0, 8);
        String logFileName = jobName + "-" + date + "-" + shortHash;
        MDC.put(MDC_LOG_PATH, jobName + "/" + logFileName);
        super.beforeJob(jobExecution);

        try {
            BatchExecutionSummary summary = BatchExecutionSummary.builder()
                    .jobName(jobName)
                    .status(BatchStatus.STARTED.name())
                    .startTime(toOffset(jobExecution.getStartTime()))
                    // Stored from the start so the log can be read while the job runs
                    .logFileName(logFileName + ".log")
                    .build();

            // Empty while the history can't be read; afterJob then records the whole execution
            history.recordStarted(jobExecution.getId(), summary)
                    .ifPresent(stableId -> log.info("Batch job started: {} - Stable execution ID: {}", jobName, stableId));
        } catch (Exception e) {
            log.error("Failed to write STARTED entry to JSON", e);
        }
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        try {
            // Log end banner before MDC cleanup so it's captured in the per-execution log file
            super.afterJob(jobExecution);

            BatchExecutionSummary summary = createSummary(jobExecution);
            String logPath = MDC.get(MDC_LOG_PATH);
            if (logPath != null && logPath.contains("/")) {
                summary.setLogFileName(logPath.substring(logPath.lastIndexOf('/') + 1) + ".log");
            }

            history.recordFinished(jobExecution.getId(), summary);
            logExecutionSummary(summary.getJobName(), summary);

        } catch (Exception e) {
            log.error("Failed to export batch execution to JSON", e);
        } finally {
            MDC.remove(MDC_EXECUTION_ID);
            MDC.remove(MDC_JOB_NAME);
            MDC.remove(MDC_LOG_PATH);
        }
    }

    /**
     * Create execution summary from JobExecution.
     */
    private BatchExecutionSummary createSummary(JobExecution jobExecution) {
        String jobName = jobExecution.getJobInstance().getJobName();

        Map<String, Object> params = new LinkedHashMap<>();
        jobExecution.getJobParameters().parameters()
                .forEach(p -> params.put(p.name(), p.value()));

        List<BatchStepSummary> steps = jobExecution.getStepExecutions().stream()
                .map(step -> new BatchStepSummary(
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

        BatchExecutionSummary summary = BatchExecutionSummary.builder()
                .jobName(jobName)
                .status(jobExecution.getStatus().name())
                .exitCode(jobExecution.getExitStatus().getExitCode())
                .exitMessage(jobExecution.getExitStatus().getExitDescription())
                .startTime(toOffset(jobExecution.getStartTime()))
                .endTime(toOffset(jobExecution.getEndTime()))
                .parameters(params)
                .steps(steps)
                .build();

        if (jobExecution.getStatus() == BatchStatus.FAILED && !jobExecution.getAllFailureExceptions().isEmpty()) {
            Throwable firstException = jobExecution.getAllFailureExceptions().getFirst();
            summary.setErrorMessage(firstException.getMessage());
        }

        return summary;
    }

    /**
     * Log execution summary.
     */
    private void logExecutionSummary(String jobName, BatchExecutionSummary summary) {
        Duration duration = Duration.between(
                summary.getStartTime(),
                summary.getEndTime());
        log.info("Batch job completed: {} - Status: {}, Duration: {}ms", jobName, summary.getStatus(), duration.toMillis());

        if (summary.getErrorMessage() != null) {
            log.error("Job {} failed with error: {}", jobName, summary.getErrorMessage());
        }
    }

    private OffsetDateTime toOffset(LocalDateTime localDateTime) {
        return DateTimeUtils.toOffset(localDateTime, clock.getZone());
    }
}
