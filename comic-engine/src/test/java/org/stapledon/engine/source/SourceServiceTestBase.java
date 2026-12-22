package org.stapledon.engine.source;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.downloader.IndexedComicDownloaderStrategy;
import org.stapledon.engine.management.ComicAvatarService;
import org.stapledon.engine.management.ComicRecordService;

/**
 * Two stub sources and the comics configured in memory, for the tests of the services behind the Sources page. Queued work runs at once.
 */
abstract class SourceServiceTestBase {

    static final Instant NOW = Instant.parse("2026-09-28T11:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @TempDir
    Path cacheRoot;

    final StubSource daily = new StubSource("daily");
    final StubSource numbered = new StubSource("numbered", mock(IndexedComicDownloaderStrategy.class));
    final Map<Integer, ComicItem> stored = new ConcurrentHashMap<>();
    /** An edit by someone else, landing after the service read the comic and before its own update. */
    Runnable duringTheNextUpdate = () -> { };
    ComicRecordService comics;
    ComicAvatarService comicAvatars;
    SourceRegistry registry;
    SourceCatalogRepository repository;
    CatalogThumbnailService thumbnails;
    StartDetectionService starts;
    CatalogRefreshService refreshes;
    SourceCatalogService catalog;

    @BeforeEach
    void setUpSources() {
        comics = mock(ComicRecordService.class);
        comicAvatars = mock(ComicAvatarService.class);
        when(comics.getAllComics()).thenAnswer(_ -> new ArrayList<>(stored.values()));
        when(comics.getComic(anyInt())).thenAnswer(inv -> Optional.ofNullable(stored.get(inv.<Integer>getArgument(0))));
        when(comics.createComic(any())).thenAnswer(inv -> {
            ComicItem comic = inv.<ComicItem>getArgument(0).toBuilder().id(stored.size() + 1).build();
            stored.put(comic.getId(), comic);
            return Optional.of(comic);
        });
        when(comics.updateComic(anyInt(), any())).thenAnswer(inv -> {
            duringTheNextUpdate.run();
            UnaryOperator<ComicItem> change = inv.getArgument(1);
            return Optional.ofNullable(stored.computeIfPresent(inv.getArgument(0), (_, current) -> change.apply(current)));
        });

        registry = new SourceRegistry(List.of(daily, numbered), mock(DownloaderFacade.class));
        repository = new SourceCatalogRepository(CacheProperties.builder().location(cacheRoot.toString()).build(), GsonUtils.createGson(), CLOCK);
        starts = new StartDetectionService(registry, repository, comics, Runnable::run);
        refreshes = new CatalogRefreshService(registry, repository, comics, starts, CLOCK);
        thumbnails = mock(CatalogThumbnailService.class);
        catalog = new SourceCatalogService(registry, repository, comics, new ComicValidator(registry, comics, CLOCK),
                new AvatarRequestService(registry, comics, comicAvatars, thumbnails, Runnable::run), starts);
    }

    void listInCatalog(String identifier, String name, LocalDate start) {
        daily.catalogEntries.add(new SourceCatalogEntry(identifier, name, "Someone", null, start));
    }
}
