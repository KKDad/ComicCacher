package org.stapledon.engine.management;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.cache.CacheManager;

import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicConfig;

/**
 * What the tests on a real {@link ComicRecordService} start from.
 */
final class TestComics {

    /** No Spring cache in unit tests: the service skips eviction. */
    static final ObjectProvider<CacheManager> NO_CACHE = new StaticListableBeanFactory().getBeanProvider(CacheManager.class);

    private TestComics() {
    }

    static Comic comic() {
        return Comic.builder().id(1).name("Test Comic").author("Test Author").description("Test Description")
                .newest(LocalDate.now().minusDays(1)).oldest(LocalDate.now().minusDays(30))
                .enabled(true).avatarAvailable(true).source("gocomics").sourceIdentifier("testcomic").build();
    }

    static ComicConfig config(Comic comic) {
        ComicConfig config = new ComicConfig();
        config.setItems(new ConcurrentHashMap<>(Map.of(comic.getId(), comic)));
        return config;
    }
}
