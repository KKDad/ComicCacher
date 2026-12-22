package org.stapledon.engine.downloader;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;

/**
 * The one loop that retries a request after an HTTP 429. {@link SourceThrottleService#withRetries} runs it for catalog and page requests, and
 * {@link AbstractDailyDownloaderStrategy} for strips.
 */
@Slf4j
final class RateLimitRetries {

    private RateLimitRetries() {
    }

    /**
     * A request that can be rate limited.
     */
    @FunctionalInterface
    interface Request<T, E extends Exception> {
        T send() throws E, RateLimitedException;
    }

    /**
     * Sends {@code request}, waiting for the source's throttle before each attempt. A {@link RateLimitedException} backs the source off and tries
     * again; the one from attempt {@code maxAttempts} is rethrown without backing off, which is left to the caller. Other failures aren't retried.
     * {@code what} names the request in the log.
     */
    static <T, E extends Exception> T send(SourceThrottleService throttle, String source, String what, int maxAttempts, Request<T, E> request)
            throws E, RateLimitedException {
        for (int attempt = 1; ; attempt++) {
            throttle.await(source);
            try {
                return request.send();
            } catch (RateLimitedException e) {
                if (attempt >= maxAttempts) {
                    throw e;
                }
                Duration backoff = throttle.backOff(source, attempt, e.getRetryAfter());
                log.warn("Rate limited (HTTP 429) on {} for {}, attempt {}/{}; Retry-After={}; backing off {}s", e.getUrl(), what, attempt, maxAttempts,
                        e.getRetryAfter().map(d -> d.toSeconds() + "s").orElse("none"), backoff.toSeconds());
            }
        }
    }
}
