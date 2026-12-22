package org.stapledon.engine.batch;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.job.Job;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.util.JsonStateFile;
import org.stapledon.engine.batch.dto.BatchExecutionSummary;

/**
 * The history of batch job runs in {@code batch-executions.json}, and the ids it gives them. {@link JsonBatchExecutionTracker} adds each run as it
 * starts and ends.
 *
 * <p>Keeps each job's executions from the last {@code batch.tracking.history-days} days (default 30), and always its newest one,
 * so a job that runs rarely still shows its last run. History for a job that no longer exists is dropped; a job that is only switched off
 * in configuration keeps its history. Handles migration from
 * the legacy single-entry format automatically on read.
 *
 * <p>Queries read the file each time. While it can't be read they answer from its last known content plus the executions finished since,
 * which are added to the file with the next job once it can be read. A job that starts meanwhile is recorded when it ends.
 *
 * <p>One lock, this object's, covers assigning ids, the unsaved executions and the last known content: an id is only free if none of them has it.
 */
@Slf4j
@Component
public class BatchExecutionHistory {

    private static final String BATCH_EXECUTIONS_FILENAME = "batch-executions.json";
    /** Size guard: no job keeps more executions than this, however recent. */
    private static final int MAX_HISTORY_PER_JOB = 500;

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

    /**
     * Constructor with configurable history retention. The jobs are looked up when history is pruned, not at construction: each job
     * bean depends on this history through its listener. A job switched off in configuration has no bean, so {@link BatchJobBaseConfig#KNOWN_JOBS} adds
     * its name.
     */
    @Autowired
    public BatchExecutionHistory(
            CacheProperties cacheProperties,
            @Qualifier("gsonWithLocalDate") Gson gson,
            @Value("${batch.tracking.history-days:30}") int historyDays,
            Clock clock,
            ObjectProvider<Job> jobs) {
        this(cacheProperties, gson, historyDays, MAX_HISTORY_PER_JOB, clock.getZone().getId(), clock,
                () -> Stream.concat(BatchJobBaseConfig.KNOWN_JOBS.stream(), jobs.stream().map(Job::getName)).collect(Collectors.toSet()));
    }

    BatchExecutionHistory(CacheProperties cacheProperties, Gson gson, int historyDays, int maxHistoryPerJob, String batchTimezone, Clock clock,
            Supplier<Set<String>> knownJobNames) {
        this.gson = gson;
        this.executionsFile = new JsonStateFile<>(Path.of(cacheProperties.getLocation(), BATCH_EXECUTIONS_FILENAME), this::parseWithMigration);
        this.historyDays = historyDays;
        this.maxHistoryPerJob = maxHistoryPerJob;
        this.knownJobNames = knownJobNames;
        this.batchZone = ZoneId.of(batchTimezone);
        this.clock = clock;
    }

    /**
     * Adds a run's STARTED entry and returns its id. Empty while the file can't be read: {@link #recordFinished} then records the whole run.
     */
    public synchronized Optional<Long> recordStarted(long springBatchId, BatchExecutionSummary started) throws IOException {
        Map<String, List<BatchExecutionSummary>> executions = readExecutions();
        if (executionsFile.isUnreadable()) {
            return Optional.empty();
        }
        long stableId = stableExecutionId(springBatchId);
        started.setExecutionId(stableId);
        executions.computeIfAbsent(started.getJobName(), k -> new ArrayList<>()).addFirst(started);
        writeExecutions(executions);
        return Optional.of(stableId);
    }

    /**
     * Records a finished run. While the file can't be read, it is kept in memory and added to the file with a later run.
     */
    public synchronized void recordFinished(long springBatchId, BatchExecutionSummary finished) throws IOException {
        finished.setExecutionId(stableExecutionId(springBatchId));
        unsaved.add(finished);
        Map<String, List<BatchExecutionSummary>> executions = readExecutions();
        if (!executionsFile.isUnreadable()) {
            writeExecutions(executions);
        }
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
        // A finished execution has no name when its MDC key was lost; the one stored at the start still stands
        Optional.ofNullable(source.getLogFileName()).ifPresent(target::setLogFileName);
        target.setParameters(source.getParameters());
        target.setSteps(source.getSteps());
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
     * Adds a finished execution: over the STARTED entry written for it, or as the job's newest when there is none. Its id can belong to another run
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
}
