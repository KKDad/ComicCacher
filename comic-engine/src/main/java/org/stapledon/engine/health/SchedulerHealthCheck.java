package org.stapledon.engine.health;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.job.Job;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.stapledon.engine.batch.scheduler.DailyJobScheduler;

/**
 * Health check that every batch job has a scheduler. A job switched off in configuration has neither bean, so it isn't reported.
 * {@code /actuator/health} shows only the overall status.
 */
@Slf4j
@Component
public class SchedulerHealthCheck implements HealthIndicator {

    private final Set<String> scheduledJobs;
    private final Set<String> unscheduledJobs;

    /**
     * Compares the job beans with the scheduler beans. Spring passes empty lists when every job is switched off.
     */
    public SchedulerHealthCheck(List<Job> jobs, List<DailyJobScheduler> schedulers) {
        this.scheduledJobs = schedulers.stream().map(DailyJobScheduler::getJobName).collect(Collectors.toCollection(TreeSet::new));
        this.unscheduledJobs = jobs.stream().map(Job::getName).filter(job -> !scheduledJobs.contains(job)).collect(Collectors.toCollection(TreeSet::new));
    }

    /**
     * Logs one line at startup: the scheduled jobs, or the jobs that have no scheduler.
     */
    @PostConstruct
    public void logSchedulers() {
        if (unscheduledJobs.isEmpty()) {
            log.info("{} batch jobs have a scheduler: {}", scheduledJobs.size(), scheduledJobs);
        } else {
            log.error("Batch jobs without a scheduler, which never run on schedule: {}", unscheduledJobs);
        }
    }

    /**
     * Reports DOWN when a job has no scheduler.
     */
    @Override
    public Health health() {
        Health.Builder builder = unscheduledJobs.isEmpty() ? Health.up() : Health.down();
        return builder
                .withDetail("registeredSchedulers", scheduledJobs)
                .withDetail("missingSchedulers", unscheduledJobs)
                .build();
    }
}
