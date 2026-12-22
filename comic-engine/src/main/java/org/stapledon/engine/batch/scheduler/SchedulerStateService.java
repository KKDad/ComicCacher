package org.stapledon.engine.batch.scheduler;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.util.JsonStateFile;

/**
 * Manages runtime pause/resume state for batch job schedulers.
 * State is persisted to a JSON file so it survives application restarts.
 * <p>
 * While the file can't be read, jobs paused before the restart count as running, and changes are kept in memory. Once it can, the changes are
 * applied over the file's content and saved.
 */
@Slf4j
@Service
public class SchedulerStateService {

    private final Gson gson;
    private final JsonStateFile<Map<String, SchedulerState>> stateFile;
    private final ConcurrentHashMap<String, SchedulerState> states = new ConcurrentHashMap<>();

    private static final String STATE_FILENAME = "scheduler-state.json";

    /**
     * Constructs a SchedulerStateService and loads persisted state.
     */
    public SchedulerStateService(CacheProperties cacheProperties, @Qualifier("gsonWithLocalDate") Gson gson) {
        this.gson = gson;
        this.stateFile = new JsonStateFile<>(Path.of(cacheProperties.getLocation(), STATE_FILENAME), this::parse);
        loadStates();
    }

    /**
     * Checks whether the given job is currently paused.
     */
    public boolean isPaused(String jobName) {
        return getState(jobName)
                .map(SchedulerState::paused)
                .orElse(false);
    }

    /**
     * Sets the paused state for a job and persists the change.
     */
    public void setPaused(String jobName, boolean paused, String username) {
        var state = new SchedulerState(paused, OffsetDateTime.now(ZoneOffset.UTC), username);
        states().put(jobName, state);
        persistStates();
        log.info("Job {} {} by {}", jobName, paused ? "paused" : "resumed", username);
    }

    /**
     * Returns the current state for a specific job, if any.
     */
    public Optional<SchedulerState> getState(String jobName) {
        return Optional.ofNullable(states().get(jobName));
    }

    /**
     * Returns a snapshot of all scheduler states.
     */
    public Map<String, SchedulerState> getAllStates() {
        return Map.copyOf(states());
    }

    /**
     * The states, trying the file again if the last read failed.
     */
    private Map<String, SchedulerState> states() {
        if (stateFile.isUnreadable()) {
            loadStates();
        }
        return states;
    }

    private synchronized void loadStates() {
        try {
            Map<String, SchedulerState> loaded = stateFile.read().orElseGet(Map::of);
            boolean changedMeanwhile = !states.isEmpty();
            loaded.forEach(states::putIfAbsent);
            log.info("Loaded scheduler states for {} jobs", loaded.size());
            if (changedMeanwhile) {
                persistStates();
            }
        } catch (IOException _) {
            log.debug("Scheduler states not loaded; trying again on the next use");
        }
    }

    private Map<String, SchedulerState> parse(String json) {
        // copyOf refuses a job without a state, which makes the file corrupt
        return Optional.ofNullable(gson.fromJson(json, new TypeToken<Map<String, SchedulerState>>() {
        })).map(Map::copyOf).orElse(null);
    }

    private synchronized void persistStates() {
        if (stateFile.isUnreadable()) {
            return;
        }
        try {
            stateFile.write(gson.toJson(new HashMap<>(states)));
        } catch (IOException e) {
            log.error("Failed to persist scheduler states", e);
        }
    }

    /**
     * Represents the pause/resume state for a single job scheduler.
     */
    public record SchedulerState(boolean paused, OffsetDateTime lastToggled, String toggledBy) {
    }
}
