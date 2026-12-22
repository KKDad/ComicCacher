package org.stapledon.engine.batch.scheduler;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.util.List;

/**
 * Registers a cron trigger for every {@link DailyJobScheduler} bean, on the scheduler's own cron expression and timezone. A job switched off with
 * {@code batch.<job>.enabled=false} has no scheduler bean, so it gets no trigger and the other jobs run as usual.
 *
 * <p>
 * The triggers run on the application's {@code TaskScheduler}, as {@code @Scheduled} methods do: with {@code spring.threads.virtual.enabled=true} each
 * run gets its own virtual thread, so a long job doesn't hold up the others.
 */
@Component
@RequiredArgsConstructor
public class SchedulerTriggers implements SchedulingConfigurer {

    private final List<DailyJobScheduler> schedulers;

    /**
     * Adds the triggers. A cron of {@code -} leaves the job without one, as it does for {@code @Scheduled}.
     */
    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        schedulers.stream()
                .filter(scheduler -> !Scheduled.CRON_DISABLED.equals(scheduler.getCronExpression()))
                .map(scheduler -> new CronTask(scheduler::executeScheduled,
                        new CronTrigger(scheduler.getCronExpression(), ZoneId.of(scheduler.getTimezone()))))
                .forEach(registrar::addCronTask);
    }
}
