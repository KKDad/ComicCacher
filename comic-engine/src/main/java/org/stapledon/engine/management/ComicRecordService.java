package org.stapledon.engine.management;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

import org.stapledon.common.dto.ComicConfig;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.StartSource;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ComicStorageFacade;

/**
 * The comics themselves: lists them, and creates, changes and deletes them. The only writer of comics.json, so it owns the lock on it and the cached
 * comic list.
 */
@Slf4j
@Service
public class ComicRecordService {

    /** The Caffeine cache holding {@link #getAllComics()}; comic-api's CaffeineCacheConfiguration creates it. */
    static final String COMIC_METADATA_CACHE = "comicMetadata";

    private final ComicStorageFacade storageFacade;
    private final ComicConfigurationService configFacade;
    private final ObjectProvider<CacheManager> cacheManager;

    /** Serialises every write to comics.json (load, change, save), and id assignment. */
    private final Object configLock = new Object();

    /**
     * In-memory cache of comics for O(1) lookups.
     * <p>
     * This is the PRIMARY SOURCE during runtime - the config file serves as the
     * persistence layer. Changes are written through to config but reads are
     * always served from this cache.
     * </p>
     * <p>
     * IMPORTANT:
     * <ul>
     *   <li>If config file is modified externally, call {@link #refreshComicList()}</li>
     *   <li>Only one instance may use a cache root: a second one would keep serving, and saving, its own copy</li>
     *   <li>All mutation methods automatically update both cache and config file</li>
     * </ul>
     * </p>
     * <p>
     * Thread safety: ConcurrentHashMap provides thread-safe read/write operations.
     * Every write-through to the config file goes through {@link #persist(ComicItem)}, which holds {@link #configLock}.
     * </p>
     */
    private final Map<Integer, ComicItem> comics = new ConcurrentHashMap<>();

    public ComicRecordService(ComicStorageFacade storageFacade, ComicConfigurationService configFacade, ObjectProvider<CacheManager> cacheManager) {
        this.storageFacade = storageFacade;
        this.configFacade = configFacade;
        this.cacheManager = cacheManager;

        // Load comics from configuration
        refreshComicList();

        log.info("Comic configuration loaded.");
    }

    /**
     * Gets a list of all available comics.
     */
    @Cacheable(value = COMIC_METADATA_CACHE, key = "'allComics'")
    public List<ComicItem> getAllComics() {
        List<ComicItem> result = new ArrayList<>(comics.values());
        Collections.sort(result);
        return result;
    }

    /**
     * Gets a specific comic by its ID.
     */
    public Optional<ComicItem> getComic(int comicId) {
        return Optional.ofNullable(comics.get(comicId));
    }

    /**
     * Creates a new comic with the provided details.
     * Returns the created comic if successful, empty otherwise.
     * <p>
     * An id of 0 means "assign one": the new comic gets the highest existing id plus one. An explicit id that is already taken fails.
     */
    public Optional<ComicItem> createComic(ComicItem comicItem) {
        synchronized (configLock) {
            ComicItem toCreate = comicItem;
            if (toCreate.getId() == 0) {
                int nextId = comics.keySet().stream().mapToInt(Integer::intValue).max().orElse(0) + 1;
                toCreate = toCreate.toBuilder().id(nextId).build();
            }
            if (comics.containsKey(toCreate.getId())) {
                return Optional.empty();
            }
            return Optional.of(persist(toCreate));
        }
    }

    /**
     * Changes a comic: {@code change} gets the comic as it is now and returns it changed, or the same instance to leave it alone. No other write can come
     * between, so base every decision on the comic passed in, not on one read earlier. Keep {@code change} quick: other writes wait for it.
     * Returns the comic as saved, or empty when it doesn't exist.
     */
    public Optional<ComicItem> updateComic(int comicId, UnaryOperator<ComicItem> change) {
        synchronized (configLock) {
            return Optional.ofNullable(comics.get(comicId)).map(current -> {
                ComicItem changed = change.apply(current);
                return changed == current ? current : persist(changed);
            });
        }
    }

    /**
     * Deletes a comic and its strips.
     * Returns false when the comic doesn't exist, or when its strips or its entry in comics.json couldn't be removed; it is then still listed.
     * <p>
     * The strips go first: if they can't be removed nothing has changed, and if comics.json can't be written the comic stays listed without strips, so
     * deleting it again finishes the job either way.
     */
    public boolean deleteComic(int comicId) {
        Optional<ComicItem> found = getComic(comicId);
        if (found.isEmpty() || !storageFacade.deleteComic(ComicIdentifier.from(found.get()))) {
            return false;
        }
        synchronized (configLock) {
            ComicConfig config = configFacade.loadComicConfig();
            // Not the comic found above: it may have been edited while its strips were moved
            Optional<ComicItem> removed = Optional.ofNullable(config.getItems().remove(comicId));
            if (!configFacade.saveComicConfig(config)) {
                removed.ifPresent(comic -> config.getItems().put(comicId, comic));
                return false;
            }
            comics.remove(comicId);
        }
        evictComicList();
        return true;
    }

    /**
     * Refreshes the comic list from storage and configuration.
     * This ensures that the in-memory comic list matches the persisted state.
     */
    public void refreshComicList() {
        long startTime = System.currentTimeMillis();
        try {
            // Load comic configuration
            ComicConfig comicConfig = configFacade.loadComicConfig();

            // Clear and reload comics
            comics.clear();
            if (comicConfig.getItems() != null) {
                comics.putAll(comicConfig.getItems());
            }

            // Sync oldest/newest dates and avatarAvailable flag from the actual index. The dates are derived from the index and only
            // refreshed in memory; comics.json is rewritten only when a stored setting changes (the avatar flag or a corrected start)
            int synced = 0;
            boolean storedSettingChanged = false;
            for (Map.Entry<Integer, ComicItem> entry : comics.entrySet()) {
                ComicItem comic = entry.getValue();
                ComicIdentifier id = ComicIdentifier.from(comic);
                Optional<LocalDate> actualOldest = storageFacade.getOldestDateWithComic(id);
                Optional<LocalDate> actualNewest = storageFacade.getNewestDateWithComic(id);
                boolean avatarExists = storageFacade.avatarExists(id);

                boolean datesStale = actualOldest.isPresent() && !actualOldest.get().equals(comic.getOldest())
                        || actualNewest.isPresent() && !actualNewest.get().equals(comic.getNewest());
                boolean avatarStale = avatarExists != comic.isAvatarAvailable();

                if (datesStale || avatarStale) {
                    ComicItem updated = correctStart(comic.toBuilder()
                            .oldest(actualOldest.orElse(comic.getOldest()))
                            .newest(actualNewest.orElse(comic.getNewest()))
                            .avatarAvailable(avatarExists)
                            .build());
                    entry.setValue(updated);
                    comicConfig.getItems().put(updated.getId(), updated);
                    synced++;
                    if (avatarStale || !Objects.equals(updated.getSourceStartDate(), comic.getSourceStartDate())) {
                        storedSettingChanged = true;
                    }
                }
            }
            if (storedSettingChanged) {
                synchronized (configLock) {
                    configFacade.saveComicConfig(comicConfig);
                }
                log.info("Synced comic metadata from index for {} comics and saved the configuration", synced);
            } else if (synced > 0) {
                log.info("Synced comic dates from index for {} comics", synced);
            }
            evictComicList();

            long duration = System.currentTimeMillis() - startTime;
            log.info("Refreshed comic list: loaded {} comics in {}ms", comics.size(), duration);
        } catch (Exception e) {
            log.error("Error refreshing comic list: {}", e.getMessage(), e);
        }
    }

    /**
     * Saves a comic to memory and to comics.json under {@link #configLock}, then drops the cached comic list. Every comic write goes through here, so
     * the list never goes stale ({@code @CacheEvict} would not fire for calls from inside this class). A start date that a stored strip proves wrong is
     * corrected on the way (see {@link #correctStart(ComicItem)}).
     */
    private ComicItem persist(ComicItem comic) {
        ComicItem toSave = correctStart(comic);
        synchronized (configLock) {
            comics.put(toSave.getId(), toSave);
            ComicConfig config = configFacade.loadComicConfig();
            config.getItems().put(toSave.getId(), toSave);
            configFacade.saveComicConfig(config);
        }
        evictComicList();
        return toSave;
    }

    /**
     * A stored strip older than the comic's start date proves the start date wrong, even one an admin set: moves {@code sourceStartDate} back to the
     * oldest stored strip. Keeps a manual origin, since the admin's value was only off by what is now on disk.
     */
    private static ComicItem correctStart(ComicItem comic) {
        LocalDate start = comic.getSourceStartDate();
        LocalDate oldest = comic.getOldest();
        if (start == null || oldest == null || !oldest.isBefore(start)) {
            return comic;
        }
        log.warn("Start date for {} corrected from {} to {} (strip on disk)", comic.getName(), start, oldest);
        log.info("AUDIT comic start date corrected: id={}, name={}, from={}, to={}, reason=strip on disk", comic.getId(), comic.getName(), start, oldest);
        return comic.toBuilder()
                .sourceStartDate(oldest)
                .startSource(comic.getStartSource() != null ? comic.getStartSource() : StartSource.DETECTED)
                .build();
    }

    private void evictComicList() {
        CacheManager manager = cacheManager.getIfAvailable();
        if (manager == null) {
            return;
        }
        Cache cache = manager.getCache(COMIC_METADATA_CACHE);
        if (cache != null) {
            cache.clear();
        }
    }
}
