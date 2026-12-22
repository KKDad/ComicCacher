package org.stapledon.engine.batch;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.slf4j.MDC;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.util.DateTimeUtils;
import org.stapledon.common.util.JsonStateFile;
import org.stapledon.engine.batch.dto.BatchExecutionSummary;
import org.stapledon.engine.batch.dto.BatchStepSummary;

/**
 * Exports Spring Batch job execution data to JSON file for monitoring and
 * history tracking.
 * Implements JobExecutionListener to automatically export after each job
 * completion.
 * Uses gsonWithLocalDate bean for proper OffsetDateTime serialization.
 *
 * <p>Keeps each job's executions from the last {@code batch.tracking.history-days} days (default 30), and always its newest one,
 * so a job that runs rarely still shows its last run. History for a job that no longer exists is dropped; a job that is only switched off
 * in configuration keeps its history. Handles migration from
 * the legacy single-entry format automatically on read.
 *
 * <p>Spring Batch returns {@link LocalDateTime} from {@code JobExecution} and
 * {@code StepExecution}, recorded in the JVM's default zone. Those
 * values are converted to {@link OffsetDateTime} in {@code batch.timezone} at this
 * boundary (see {@link DateTimeUtils#toOffset}) so persisted data carries an explicit offset.
 *
 * <p>Queries read the file each time. While it can't be read they answer from its last known content plus the executions finished since,
 * which are added to the file with the next job once it can be read. A job that starts meanwhile is recorded when it ends.
 */
@Slf4j
@Component
public class JsonBatchExecutionTracker extends LoggingJobExecutionListener implements JobExecutionListener {

    private final Gson gson;
    private final JsonStateFile<Map<String, List<BatchExecutionSummary>>> executionsFile;
    private final int historyDays;
    private final int maxHistoryPerJob;
    private final Supplier<Set<String>> knownJobNames;
    private final ZoneId batchZone;
    private final Clock clock;
    /** Spring Batch's id to ours, for every run since startup. Kept after a run ends: a trigger may ask for the id of a run that is already over. */
    private final Map<Long, Long> stableIds = new ConcurrentHashMap<>();

    /** The file's content when it was last read or written. */
    private Map<String, List<BatchExecutionSummary>> lastKnown = Map.of();
    /** Finished executions that aren't in the file yet, oldest first. */
    private final List<BatchExecutionSummary> unsaved = new ArrayList<>();

    private static final String BATCH_EXECUTIONS_FILENAME = "batch-executions.json";
    /** Size guard: no job keeps more executions than this, however recent. */
    private static final int MAX_HISTORY_PER_JOB = 500;
    private static final String MDC_EXECUTION_ID = "batchJobExecutionId";
    private static final String MDC_JOB_NAME = "batchJobName";
    private static final String MDC_LOG_PATH = "batchLogPath";

    /**
     * Constructor with configurable history retention. The jobs are looked up when history is pruned, not at construction: each job
     * bean depends on this listener. A job switched off in configuration has no bean, so {@link BatchJobBaseConfig#KNOWN_JOBS} adds its name.
     */
    @Autowired
    public JsonBatchExecutionTracker(
            CacheProperties cacheProperties,
            @Qualifier("gsonWithLocalDate") Gson gson,
            @Value("${batch.tracking.history-days:30}") int historyDays,
            Clock clock,
            ObjectProvider<Job> jobs) {
        this(cacheProperties, gson, historyDays, MAX_HISTORY_PER_JOB, clock.getZone().getId(), clock,
                () -> Stream.concat(BatchJobBaseConfig.KNOWN_JOBS.stream(), jobs.stream().map(Job::getName)).collect(Collectors.toSet()));
    }

    JsonBatchExecutionTracker(CacheProperties cacheProperties, Gson gson, int historyDays, int maxHistoryPerJob, String batchTimezone, Clock clock,
            Supplier<Set<String>> knownJobNames) {
        this.gson = gson;
        this.executionsFile = new JsonStateFile<>(Path.of(cacheProperties.getLocation(), BATCH_EXECUTIONS_FILENAME), this::parseWithMigration);
        this.historyDays = historyDays;
        this.maxHistoryPerJob = maxHistoryPerJob;
        this.knownJobNames = knownJobNames;
        this.batchZone = ZoneId.of(batchTimezone);
        this.clock = clock;
    }

    private OffsetDateTime toOffset(LocalDateTime localDateTime) {
        return DateTimeUtils.toOffset(localDateTime, batchZone);
    }

    @Override
    public synchronized void beforeJob(JobExecution jobExecution) {
        // Set MDC before super.beforeJob() so the start banner is captured in the per-execution log file
        MDC.put(MDC_EXECUTION_ID, String.valueOf(jobExecution.getId()));
        MDC.put(MDC_JOB_NAME, jobExecution.getJobInstance().getJobName());
        String jobName = jobExecution.getJobInstance().getJobName();
        String date = LocalDate.now(clock.withZone(batchZone)).format(DateTimeFormatter.BASIC_ISO_DATE);
        String shortHash = UUID.randomUUID().toString().substring(0, 8);
        String logFileName = jobName + "-" + date + "-" + shortHash;
        MDC.put(MDC_LOG_PATH, jobName + "/" + logFileName);
        super.beforeJob(jobExecution);

        try {
            Map<String, List<BatchExecutionSummary>> executions = readExecutions();
            if (executionsFile.isUnreadable()) {
                // afterJob records the whole execution
                return;
            }
            long stableId = stableExecutionId(jobExecution.getId());

            BatchExecutionSummary summary = BatchExecutionSummary.builder()
                    .executionId(stableId)
                    .jobName(jobName)
                    .status(BatchStatus.STARTED.name())
                    .startTime(toOffset(jobExecution.getStartTime()))
                    // Stored from the start so the log can be read while the job runs
                    .logFileName(logFileName + ".log")
                    .build();

            executions.computeIfAbsent(jobName, k -> new ArrayList<>()).addFirst(summary);
            writeExecutions(executions);
            log.info("Batch job started: {} - Stable execution ID: {}", jobName, stableId);
        } catch (Exception e) {
            log.error("Failed to write STARTED entry to JSON", e);
        }
    }

    @Override
    public synchronized void afterJob(JobExecution jobExecution) {
        try {
            // Log end banner before MDC cleanup so it's captured in the per-execution log file
            super.afterJob(jobExecution);

            long stableId = stableExecutionId(jobExecution.getId());
            BatchExecutionSummary summary = createSummary(jobExecution, stableId);
            String logPath = MDC.get(MDC_LOG_PATH);
            if (logPath != null && logPath.contains("/")) {
                summary.setLogFileName(logPath.substring(logPath.lastIndexOf('/') + 1) + ".log");
            }

            unsaved.add(summary);
            Map<String, List<BatchExecutionSummary>> executions = readExecutions();
            if (!executionsFile.isUnreadable()) {
                writeExecutions(executions);
            }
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
     * Drops history for jobs that no longer exist, then keeps each job's executions that started within the retention window, and
     * always its newest one. Each list is newest first.
     */
    void prune(Map<String, List<BatchExecutionSummary>> executions) {
        Set<String> known = knownJobNames.get();
        if (!known.isEmpty()) {
            executions.keySet().removeIf(jobName -> !known.contains(jobName));
        }

        OffsetDateTime cutoff = OffsetDateTime.now(clock).minusDays(historyDays);
        executions.replaceAll((jobName, history) -> {
            List<BatchExecutionSummary> kept = new ArrayList<>();
            for (int i = 0; i < history.size() && kept.size() < maxHistoryPerJob; i++) {
                BatchExecutionSummary execution = history.get(i);
                if (i == 0 || execution.getStartTime() != null && !execution.getStartTime().isBefore(cutoff)) {
                    kept.add(execution);
                }
            }
            return kept;
        });
    }

    /**
     * The id of a run in {@code batch-executions.json}, and the only one the API shows. Spring Batch's own ids live in an in-memory database and start again
     * at 1 after a restart. Assigned when first asked for: by the trigger, or by the run itself if it starts first.
     */
    public synchronized long stableExecutionId(long springBatchId) {
        return Optional.ofNullable(stableIds.get(springBatchId)).orElseGet(() -> {
            long assigned = nextStableId(readExecutions());
            stableIds.put(springBatchId, assigned);
            return assigned;
        });
    }

    /**
     * Spring Batch's id for a run, or empty when it ran before the last restart.
     */
    public Optional<Long> findSpringBatchId(long stableId) {
        return stableIds.entrySet().stream()
                .filter(entry -> entry.getValue() == stableId)
                .map(Map.Entry::getKey)
                .findFirst();
    }

    /**
     * One more than any id in {@code executions} or already assigned: an id given to a trigger is in the file only once its run starts.
     * Must be called within a synchronized context.
     */
    private long nextStableId(Map<String, List<BatchExecutionSummary>> executions) {
        LongStream stored = executions.values().stream()
                .flatMap(List::stream)
                .filter(s -> s.getExecutionId() != null)
                .mapToLong(BatchExecutionSummary::getExecutionId);
        LongStream assigned = stableIds.values().stream().mapToLong(Long::longValue);
        return LongStream.concat(stored, assigned).max().orElse(0L) + 1;
    }

    /**
     * Update an existing STARTED summary in-place with final execution data.
     */
    private void updateSummaryInPlace(BatchExecutionSummary target, BatchExecutionSummary source) {
        target.setStatus(source.getStatus());
        target.setExitCode(source.getExitCode());
        target.setExitMessage(source.getExitMessage());
        target.setStartTime(source.getStartTime());
        target.setEndTime(source.getEndTime());
        target.setErrorMessage(source.getErrorMessage());
        // afterJob has no name to give when the MDC key is gone; the one beforeJob stored still stands
        Optional.ofNullable(source.getLogFileName()).ifPresent(target::setLogFileName);
        target.setParameters(source.getParameters());
        target.setSteps(source.getSteps());
    }

    /**
     * Create execution summary from JobExecution.
     */
    private BatchExecutionSummary createSummary(JobExecution jobExecution, long stableId) {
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
                .executionId(stableId)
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
     * The file's executions, or its last known ones while it can't be read, plus those not saved yet. The lists are the caller's to change.
     */
    private synchronized Map<String, List<BatchExecutionSummary>> readExecutions() {
        try {
            lastKnown = executionsFile.read().orElseGet(HashMap::new);
        } catch (IOException _) {
            log.debug("Using the last known batch executions");
        }
        Map<String, List<BatchExecutionSummary>> executions = new HashMap<>();
        lastKnown.forEach((jobName, history) -> executions.put(jobName, new ArrayList<>(history)));
        unsaved.forEach(summary -> record(executions, summary));
        return executions;
    }

    /**
     * Adds a finished execution: over the STARTED entry beforeJob wrote for it, or as the job's newest when there is none. Its id can belong to another run
     * when it was assigned before the file could be read; it then gets the next free one.
     */
    private void record(Map<String, List<BatchExecutionSummary>> executions, BatchExecutionSummary summary) {
        List<BatchExecutionSummary> jobHistory = executions.computeIfAbsent(summary.getJobName(), k -> new ArrayList<>());
        Optional<BatchExecutionSummary> started = jobHistory.stream().filter(entry -> isSameRun(entry, summary)).findFirst();
        if (started.isPresent()) {
            updateSummaryInPlace(started.get(), summary);
            return;
        }
        boolean idTaken = executions.values().stream().flatMap(List::stream).anyMatch(entry -> summary.getExecutionId().equals(entry.getExecutionId()));
        jobHistory.addFirst(idTaken ? summary.toBuilder().executionId(nextStableId(executions)).build() : summary);
    }

    private static boolean isSameRun(BatchExecutionSummary entry, BatchExecutionSummary summary) {
        return summary.getExecutionId().equals(entry.getExecutionId()) && Objects.equals(toInstant(entry.getStartTime()), toInstant(summary.getStartTime()));
    }

    private static Instant toInstant(OffsetDateTime time) {
        return Optional.ofNullable(time).map(OffsetDateTime::toInstant).orElse(null);
    }

    /**
     * Parse JSON, detecting legacy single-entry format and migrating to list format. Null for an empty document, which makes the file corrupt.
     */
    Map<String, List<BatchExecutionSummary>> parseWithMigration(String json) {
        JsonObject root = gson.fromJson(json, JsonObject.class);
        if (root == null) {
            return null;
        }

        // Detect format: if any top-level value is an array, it's the new format
        boolean isNewFormat = root.entrySet().stream()
                .anyMatch(entry -> entry.getValue().isJsonArray());

        if (isNewFormat) {
            Type type = new TypeToken<Map<String, List<BatchExecutionSummary>>>() {
            }.getType();
            Map<String, List<BatchExecutionSummary>> result = gson.fromJson(root, type);
            // Ensure mutable lists
            Map<String, List<BatchExecutionSummary>> mutable = new HashMap<>();
            if (result != null) {
                result.forEach((k, v) -> mutable.put(k, new ArrayList<>(v)));
            }
            return mutable;
        }

        // Legacy format: Map<String, BatchExecutionSummary> — wrap each in a list
        log.info("Migrating batch-executions.json from legacy single-entry format to list format");
        Map<String, List<BatchExecutionSummary>> migrated = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            BatchExecutionSummary legacy = gson.fromJson(entry.getValue(), BatchExecutionSummary.class);
            if (legacy != null) {
                // Backfill jobName if missing in legacy data
                if (legacy.getJobName() == null) {
                    legacy.setJobName(entry.getKey());
                }
                migrated.put(entry.getKey(), new ArrayList<>(List.of(legacy)));
            }
        }
        return migrated;
    }

    /**
     * Prunes the executions and writes them to the file. They came from readExecutions(), so they hold the unsaved ones too.
     */
    private void writeExecutions(Map<String, List<BatchExecutionSummary>> executions) throws IOException {
        prune(executions);
        executionsFile.write(gson.toJson(executions));
        lastKnown = executions;
        unsaved.clear();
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

    // ==================== Public Read Methods ====================

    /**
     * Gets the last execution summary for a specific job.
     */
    public Optional<BatchExecutionSummary> getLastExecution(String jobName) {
        Map<String, List<BatchExecutionSummary>> executions = readExecutions();
        return Optional.ofNullable(executions.get(jobName))
                .filter(list -> !list.isEmpty())
                .map(List::getFirst);
    }

    /**
     * Gets execution history for a specific job.
     */
    public List<BatchExecutionSummary> getExecutionHistory(String jobName, int count) {
        Map<String, List<BatchExecutionSummary>> executions = readExecutions();
        List<BatchExecutionSummary> history = executions.getOrDefault(jobName, List.of());
        return history.stream()
                .limit(count)
                .toList();
    }

    /**
     * Gets execution history for a specific job within a date range.
     */
    public List<BatchExecutionSummary> getExecutionHistoryForDateRange(String jobName, LocalDate start, LocalDate end) {
        Map<String, List<BatchExecutionSummary>> executions = readExecutions();
        List<BatchExecutionSummary> history = executions.getOrDefault(jobName, List.of());
        return history.stream()
                .filter(s -> s.getStartTime() != null)
                .filter(s -> {
                    LocalDate executionDate = s.getStartTime().atZoneSameInstant(batchZone).toLocalDate();
                    return !executionDate.isBefore(start) && !executionDate.isAfter(end);
                })
                .toList();
    }

    /**
     * Gets a specific execution by its stable ID, scanning all jobs.
     */
    public Optional<BatchExecutionSummary> getExecution(long executionId) {
        Map<String, List<BatchExecutionSummary>> executions = readExecutions();
        return executions.values().stream()
                .flatMap(List::stream)
                .filter(s -> s.getExecutionId() != null && s.getExecutionId() == executionId)
                .findFirst();
    }

    /**
     * Checks if a job has already run today (based on recorded end time). "Today" is the date in {@code batch.timezone}, the zone the cron
     * schedules run in, whatever the JVM's default zone is.
     */
    public boolean hasJobRunToday(String jobName) {
        LocalDate today = LocalDate.now(clock.withZone(batchZone));
        return getLastExecution(jobName)
                .filter(summary -> summary.getEndTime() != null)
                .filter(summary -> summary.getEndTime().atZoneSameInstant(batchZone).toLocalDate().equals(today))
                .isPresent();
    }

}
