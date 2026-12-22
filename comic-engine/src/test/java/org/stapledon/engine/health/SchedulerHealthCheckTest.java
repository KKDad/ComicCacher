package org.stapledon.engine.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.batch.core.job.Job;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.stapledon.engine.batch.scheduler.DailyJobScheduler;

class SchedulerHealthCheckTest {

    static Stream<Arguments> jobsAndSchedulers() {
        return Stream.of(
                Arguments.of(List.of("JobA", "JobB"), List.of("JobA", "JobB"), Status.UP, Set.of()),
                Arguments.of(List.of("JobA", "JobB"), List.of("JobA"), Status.DOWN, Set.of("JobB")),
                Arguments.of(List.of(), List.of(), Status.UP, Set.of()));
    }

    @ParameterizedTest
    @MethodSource("jobsAndSchedulers")
    void reportsJobsWithoutAScheduler(List<String> jobs, List<String> scheduled, Status status, Set<String> missing) {
        Health health = new SchedulerHealthCheck(jobs.stream().map(SchedulerHealthCheckTest::job).toList(),
                scheduled.stream().map(SchedulerHealthCheckTest::scheduler).toList()).health();

        assertThat(health.getStatus()).isEqualTo(status);
        assertThat(health.getDetails()).containsEntry("missingSchedulers", missing);
    }

    private static Job job(String name) {
        Job job = mock(Job.class);
        when(job.getName()).thenReturn(name);
        return job;
    }

    private static DailyJobScheduler scheduler(String name) {
        DailyJobScheduler scheduler = mock(DailyJobScheduler.class);
        when(scheduler.getJobName()).thenReturn(name);
        return scheduler;
    }
}
