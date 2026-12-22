package org.stapledon.infrastructure.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.stapledon.common.config.CaffeineCacheProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * The Caffeine cache manager. It has one cache, {@code comicMetadata}, which ComicManagementFacade in comic-engine uses for the comic list.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableCaching
@ConditionalOnProperty(name = "comics.cache.caffeine.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class CaffeineCacheConfiguration {

    private final CaffeineCacheProperties cacheProperties;

    public static final String COMIC_METADATA_CACHE = "comicMetadata";

    /**
     * Creates and configures the Caffeine cache manager.
     */
    @Bean
    public CacheManager cacheManager() {
        log.info("Initializing Caffeine cache manager with properties: {}", cacheProperties);

        CaffeineCacheManager cacheManager = new CaffeineCacheManager(
                COMIC_METADATA_CACHE);

        // Configure cache builder
        cacheManager.setCacheSpecification(buildCacheSpec());

        log.info("Caffeine cache manager initialized with caches: {}",
                COMIC_METADATA_CACHE);

        return cacheManager;
    }

    /**
     * Builds the cache specification string from the {@code comics.cache.caffeine.metadata} settings.
     */
    private String buildCacheSpec() {
        return String.format("maximumSize=%d,expireAfterWrite=%dm",
                cacheProperties.getMetadata().getMaxSize(),
                cacheProperties.getMetadata().getTtlMinutes());
    }
}
