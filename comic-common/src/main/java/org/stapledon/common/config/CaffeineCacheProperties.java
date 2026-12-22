package org.stapledon.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

/**
 * Configuration properties for Caffeine cache settings.
 * Maps to comics.cache.caffeine.* properties in application.properties.
 */
@Getter
@ToString
@Builder
@AllArgsConstructor
@ConfigurationProperties(prefix = "comics.cache.caffeine")
public class CaffeineCacheProperties {

    private final boolean enabled;

    private final CacheConfig metadata;

    /** Configuration for an individual cache. */
    @Getter
    @ToString
    @Builder
    @AllArgsConstructor
    public static class CacheConfig {
        private final int maxSize;

        private final int ttlMinutes;
    }
}
