package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.stapledon.common.config.properties.DownloaderProperties;

class SourceThrottleServiceTest {

    @Test
    void await_whenSourceHasNoConfig_returnsImmediately() throws Exception {
        SourceThrottleService service = new SourceThrottleService(DownloaderProperties.builder().build());

        long elapsed = timeMs(() -> service.await("unknown"));

        assertThat(elapsed).isLessThan(50);
    }

    @Test
    void await_whenMaxIsZero_returnsImmediately() throws Exception {
        SourceThrottleService service = new SourceThrottleService(propertiesFor("test", 0, 0));

        long elapsed = timeMs(() -> service.await("test"));

        assertThat(elapsed).isLessThan(50);
    }

    @Test
    void await_secondCallSameSource_blocksUntilDelayElapses() throws Exception {
        long min = 100;
        long max = 100;
        SourceThrottleService service = new SourceThrottleService(propertiesFor("test", min, max));

        // Times both calls: the delay runs from the first one, so a pause between them would shorten the second
        long elapsed = timeMs(() -> {
            service.await("test");
            service.await("test");
        });

        assertThat(elapsed).isGreaterThanOrEqualTo(min - 20);
        assertThat(elapsed).isLessThan(min + 200);
    }

    @Test
    void await_concurrentCallsForDifferentSources_doNotBlockEachOther() throws Exception {
        DownloaderProperties.Source slow = DownloaderProperties.Source.builder()
                .throttle(DownloaderProperties.Throttle.builder().minDelayMs(500).maxDelayMs(500).build())
                .build();
        DownloaderProperties.Source fast = DownloaderProperties.Source.builder()
                .throttle(DownloaderProperties.Throttle.builder().minDelayMs(0).maxDelayMs(0).build())
                .build();
        DownloaderProperties props = DownloaderProperties.builder()
                .sources(Map.of("slow", slow, "fast", fast))
                .build();

        SourceThrottleService service = new SourceThrottleService(props);

        // Prime the slow source so the next slow call has to wait 500ms from here.
        long t0 = System.currentTimeMillis();
        service.await("slow");

        ExecutorService exec = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            var fastTask = exec.submit(() -> {
                start.await();
                service.await("fast");
                return System.currentTimeMillis() - t0;
            });
            var slowTask = exec.submit(() -> {
                start.await();
                service.await("slow");
                return System.currentTimeMillis() - t0;
            });

            start.countDown();

            long fastDuration = fastTask.get(2, TimeUnit.SECONDS);
            long slowDuration = slowTask.get(2, TimeUnit.SECONDS);

            // Fast source thread is not blocked by the slow source's throttle.
            assertThat(fastDuration).isLessThan(200);
            // Slow source thread waits roughly the configured 500ms.
            assertThat(slowDuration).isGreaterThanOrEqualTo(400);
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void await_jitterStaysWithinBounds() throws Exception {
        long min = 50;
        long max = 80;
        SourceThrottleService service = new SourceThrottleService(propertiesFor("jitter", min, max));

        // The first call doesn't wait. Each of the next five adds a delay to the one before, so a pause between calls can't shorten the total.
        int delays = 5;
        long elapsed = timeMs(() -> {
            for (int i = 0; i <= delays; i++) {
                service.await("jitter");
            }
        });

        assertThat(elapsed).isGreaterThanOrEqualTo(delays * min - 20).isLessThan(delays * max + 500);
    }

    @Test
    void maxAttempts_whenSourceHasNoRetryConfig_isOne() {
        SourceThrottleService service = new SourceThrottleService(propertiesFor("test", 0, 0));

        assertThat(service.maxAttempts("test")).isEqualTo(1);
        assertThat(service.maxAttempts("unknown")).isEqualTo(1);
    }

    @Test
    void maxAttempts_returnsConfiguredValue() {
        SourceThrottleService service = new SourceThrottleService(retryPropertiesFor("test", 4, 100, 1000));

        assertThat(service.maxAttempts("test")).isEqualTo(4);
    }

    @Test
    void backOff_withoutRetryAfter_doublesPerAttemptWithinJitter() {
        SourceThrottleService service = new SourceThrottleService(retryPropertiesFor("test", 4, 100, 0));

        assertThat(service.backOff("test", 1, Optional.empty()).toMillis()).isBetween(100L, 120L);
        assertThat(service.backOff("test", 2, Optional.empty()).toMillis()).isBetween(200L, 240L);
        assertThat(service.backOff("test", 3, Optional.empty()).toMillis()).isBetween(400L, 480L);
    }

    @Test
    void backOff_prefersRetryAfter_cappedAtMax() {
        SourceThrottleService service = new SourceThrottleService(retryPropertiesFor("test", 4, 100, 1000));

        assertThat(service.backOff("test", 1, Optional.of(Duration.ofMillis(500)))).isEqualTo(Duration.ofMillis(500));
        assertThat(service.backOff("test", 1, Optional.of(Duration.ofSeconds(60)))).isEqualTo(Duration.ofMillis(1000));
    }

    @Test
    void backOff_delaysNextAwaitForWholeSource_evenWhenUnthrottled() throws Exception {
        SourceThrottleService service = new SourceThrottleService(retryPropertiesFor("test", 2, 0, 0));

        long elapsed = timeMs(() -> {
            service.backOff("test", 1, Optional.of(Duration.ofMillis(200)));
            service.await("test");
        });

        assertThat(elapsed).isGreaterThanOrEqualTo(180);
        assertThat(elapsed).isLessThan(500);
    }

    @Test
    void withRetries_retriesARateLimitAndReturnsTheResult() throws Exception {
        SourceThrottleService service = new SourceThrottleService(retryPropertiesFor("retry", 3, 0, 0));
        int[] calls = {0};

        String result = service.withRetries("retry", () -> {
            calls[0]++;
            if (calls[0] < 3) {
                throw new RateLimitedException("http://x", Optional.empty());
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(calls[0]).isEqualTo(3);
    }

    @Test
    void withRetries_rethrowsTheLastRateLimit() {
        SourceThrottleService service = new SourceThrottleService(retryPropertiesFor("retry", 2, 0, 0));
        int[] calls = {0};

        assertThatThrownBy(() -> service.withRetries("retry", () -> {
            calls[0]++;
            throw new RateLimitedException("http://x", Optional.empty());
        })).isInstanceOf(RateLimitedException.class);
        assertThat(calls[0]).isEqualTo(2);
    }

    @Test
    void withRetries_doesNotRetryOtherFailures() {
        SourceThrottleService service = new SourceThrottleService(retryPropertiesFor("retry", 3, 0, 0));
        int[] calls = {0};

        assertThatThrownBy(() -> service.withRetries("retry", () -> {
            calls[0]++;
            throw new IOException("boom");
        })).isInstanceOf(IOException.class);
        assertThat(calls[0]).isEqualTo(1);
    }

    private static DownloaderProperties retryPropertiesFor(String source, int maxAttempts, long initialMs, long maxMs) {
        DownloaderProperties.Source cfg = DownloaderProperties.Source.builder()
                .throttle(DownloaderProperties.Throttle.builder().build())
                .retry(DownloaderProperties.Retry.builder().maxAttempts(maxAttempts).initialBackoffMs(initialMs).maxBackoffMs(maxMs).build())
                .build();
        return DownloaderProperties.builder()
                .sources(Map.of(source, cfg))
                .build();
    }

    private static DownloaderProperties propertiesFor(String source, long minMs, long maxMs) {
        DownloaderProperties.Source cfg = DownloaderProperties.Source.builder()
                .throttle(DownloaderProperties.Throttle.builder().minDelayMs(minMs).maxDelayMs(maxMs).build())
                .build();
        return DownloaderProperties.builder()
                .sources(Map.of(source, cfg))
                .build();
    }

    private static long timeMs(ThrowingRunnable r) throws Exception {
        long t0 = System.currentTimeMillis();
        r.run();
        return System.currentTimeMillis() - t0;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
