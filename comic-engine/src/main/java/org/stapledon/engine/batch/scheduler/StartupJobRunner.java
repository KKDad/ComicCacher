package org.stapledon.engine.batch.scheduler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.ToIntFunction;

/**
 * Handles startup behavior for batch jobs.
 *
 * <p>
 * Checks for missed runs on {@link ApplicationReadyEvent}, not in @PostConstruct, so
 * every downloader strategy and scheduler is registered by then.
 *
 * <p>
 * The makeup runs happen one after another on a background thread. Run inline,
 * they would hold up the listener, and with it the readiness state, so
 * {@code /actuator/health} would report 503 until every missed job had finished.
 *
 * <p>
 * The makeup checks run lightest {@link CatchUpWeight} first, read from each scheduler's {@code @Bean} method; equal weights keep their
 * bean registration order.
 *
 * <p>
 * Set {@code batch.startup-catch-up.enabled=false} to skip the makeup runs (the
 * integration tests do, so a background run can't race the jobs they start).
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "batch.startup-catch-up.enabled", havingValue = "true", matchIfMissing = true)
public class StartupJobRunner {

    private final Map<String, CronJobScheduler> cronSchedulers;
    private final ToIntFunction<String> weights;
    private final Executor executor;

    @Autowired
    public StartupJobRunner(Map<String, CronJobScheduler> cronSchedulers, ListableBeanFactory beanFactory) {
        this(cronSchedulers, beanName -> catchUpWeight(beanFactory, beanName), task -> Thread.ofVirtual().name("startup-catch-up").start(task));
    }

    StartupJobRunner(Map<String, CronJobScheduler> cronSchedulers, Executor executor) {
        this(cronSchedulers, beanName -> CatchUpWeight.DEFAULT, executor);
    }

    StartupJobRunner(Map<String, CronJobScheduler> cronSchedulers, ToIntFunction<String> weights, Executor executor) {
        this.cronSchedulers = cronSchedulers;
        this.weights = weights;
        this.executor = executor;
    }

    /**
     * The {@link CatchUpWeight} on the bean's {@code @Bean} method or class, or {@link CatchUpWeight#DEFAULT} without one.
     */
    static int catchUpWeight(ListableBeanFactory beanFactory, String beanName) {
        CatchUpWeight weight = beanFactory.findAnnotationOnBean(beanName, CatchUpWeight.class);
        return weight == null ? CatchUpWeight.DEFAULT : weight.value();
    }

    /**
     * Handles application ready event by starting the missed-execution checks in the background, and returns straight away.
     * Runs after all beans are initialized and the application is ready to serve
     * requests.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(100)
    public void onApplicationReady(ApplicationReadyEvent event) {
        if (cronSchedulers == null || cronSchedulers.isEmpty()) {
            log.info("No daily schedulers registered");
            return;
        }

        executor.execute(this::runMissedExecutions);
    }

    private void runMissedExecutions() {
        log.info("======== CHECKING FOR MISSED JOB EXECUTIONS ========");
        log.info("Found {} daily scheduler(s) to check", cronSchedulers.size());

        // Stable sort: equal weights keep their registration order
        cronSchedulers.entrySet().stream()
                .sorted(Comparator.comparingInt(entry -> weights.applyAsInt(entry.getKey())))
                .map(Map.Entry::getValue)
                .forEach(scheduler -> {
                    try {
                        log.debug("Checking missed execution for: {}", scheduler.getJobName());
                        scheduler.runMissedExecutionIfNeeded();
                    } catch (Exception e) {
                        log.error("Failed to check missed execution for {}: {}",
                                scheduler.getJobName(), e.getMessage(), e);
                    }
                });

        log.info("======== STARTUP JOB CHECK COMPLETE ========");
    }
}
