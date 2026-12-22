package org.stapledon.engine.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.stapledon.engine.management.TestComics.NO_CACHE;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.dto.ComicConfig;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.StartSource;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ComicStorageFacade;

@ExtendWith(MockitoExtension.class)
class ComicRecordServiceTest {

    @Mock
    private ComicStorageFacade storageFacade;

    @Mock
    private ComicConfigurationService configFacade;

    private ComicRecordService service;
    private ComicItem testComic;

    @BeforeEach
    void setUp() {
        testComic = TestComics.comic();
        when(configFacade.loadComicConfig()).thenReturn(TestComics.config(testComic));
        // Report an avatar for the test comic so refreshComicList() doesn't flag avatarAvailable as stale
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(true);
        service = new ComicRecordService(storageFacade, configFacade, NO_CACHE);
    }

    @Test
    void shouldGetAllComics() {
        // Act
        List<ComicItem> comics = service.getAllComics();

        // Assert
        assertThat(comics.size()).isEqualTo(1);
        assertThat(comics.get(0)).isEqualTo(testComic);
    }

    @Test
    void shouldGetAllComicsWithNullNames() {
        // Arrange - Create a comic config with null name comic
        ComicConfig comicConfig = new ComicConfig();
        Map<Integer, ComicItem> items = new ConcurrentHashMap<>();

        // Normal comic
        ComicItem normalComic = ComicItem.builder().id(1).name("B Comic") // B will sort after A but before C
                .build();

        // Comic with null name
        ComicItem nullNameComic = ComicItem.builder().id(2).name(null).build();

        // Another normal comic
        ComicItem anotherComic = ComicItem.builder().id(3).name("C Comic").build();

        // Yet another normal comic
        ComicItem yetAnotherComic = ComicItem.builder().id(4).name("A Comic").build();

        // Add comics to the map
        items.put(normalComic.getId(), normalComic);
        items.put(nullNameComic.getId(), nullNameComic);
        items.put(anotherComic.getId(), anotherComic);
        items.put(yetAnotherComic.getId(), yetAnotherComic);
        comicConfig.setItems(items);

        when(configFacade.loadComicConfig()).thenReturn(comicConfig);

        // Create a new instance with our test data
        ComicRecordService testService = new ComicRecordService(storageFacade, configFacade, NO_CACHE);

        // Act
        List<ComicItem> comics = testService.getAllComics();

        // Assert
        assertThat(comics.size()).isEqualTo(4);
        // Null name should be sorted first
        assertThat(comics.get(0).getName()).isEqualTo(null);
        assertThat(comics.get(1).getName()).isEqualTo("A Comic");
        assertThat(comics.get(2).getName()).isEqualTo("B Comic");
        assertThat(comics.get(3).getName()).isEqualTo("C Comic");
    }

    @Test
    void shouldGetComicById() {
        // Act
        Optional<ComicItem> comic = service.getComic(1);

        // Assert
        assertThat(comic.isPresent()).isTrue();
        assertThat(comic.get()).isEqualTo(testComic);
    }

    @Test
    void shouldReturnEmptyWhenComicNotFound() {
        // Act
        Optional<ComicItem> comic = service.getComic(999);

        // Assert
        assertThat(comic.isPresent()).isFalse();
    }

    @Test
    void shouldHandleComicItemWithNullName() {
        // Arrange - create comic with null name
        ComicItem nullNameComic = ComicItem.builder().id(123).name(null).build();

        // Add to comic config
        ComicConfig comicConfig = new ComicConfig();
        Map<Integer, ComicItem> items = new ConcurrentHashMap<>();
        items.put(nullNameComic.getId(), nullNameComic);
        comicConfig.setItems(items);

        when(configFacade.loadComicConfig()).thenReturn(comicConfig);

        // Create an instance with our null-name comic
        ComicRecordService nullNameService = new ComicRecordService(storageFacade, configFacade, NO_CACHE);

        // Act and Assert - this shouldn't throw an NPE
        assertThat(nullNameService.getAllComics().size()).isEqualTo(1);
        assertThat(nullNameService.getComic(123).get()).isEqualTo(nullNameComic);
    }

    @Test
    void shouldCreateComic() {
        // Arrange
        ComicItem newComic = ComicItem.builder().id(2).name("New Comic").build();

        // Act
        Optional<ComicItem> created = service.createComic(newComic);

        // Assert
        assertThat(created.isPresent()).isTrue();
        assertThat(created.get()).isEqualTo(newComic);
        verify(configFacade).saveComicConfig(any());
    }

    @Test
    void shouldNotCreateComicIfAlreadyExists() {
        // Act
        Optional<ComicItem> created = service.createComic(testComic);

        // Assert
        assertThat(created.isPresent()).isFalse();
        verify(configFacade, never()).saveComicConfig(any());
    }

    @Test
    void createComicAssignsTheNextId() {
        ComicItem first = service.createComic(ComicItem.builder().name("New One").build()).orElseThrow();
        ComicItem second = service.createComic(ComicItem.builder().name("New Two").build()).orElseThrow();

        assertThat(first.getId()).isEqualTo(2);
        assertThat(second.getId()).isEqualTo(3);
        assertThat(service.getComic(3)).contains(second);
    }

    @Test
    void createComicRefusesATakenExplicitId() {
        assertThat(service.createComic(ComicItem.builder().id(1).name("Clash").build())).isEmpty();
    }

    @Test
    void concurrentCreatesGetDistinctIds() throws InterruptedException {
        int perThread = 25;
        Set<Integer> ids = ConcurrentHashMap.newKeySet();
        Runnable creator = () -> {
            for (int i = 0; i < perThread; i++) {
                service.createComic(ComicItem.builder().name(Thread.currentThread().getName() + i).build()).ifPresent(c -> ids.add(c.getId()));
            }
        };
        Thread a = new Thread(creator, "a");
        Thread b = new Thread(creator, "b");
        a.start();
        b.start();
        a.join();
        b.join();

        assertThat(ids).hasSize(2 * perThread);
        assertThat(service.getAllComics()).hasSize(1 + 2 * perThread);
    }

    @Test
    void shouldUpdateComic() {
        // Arrange
        ComicItem updatedComic = ComicItem.builder().id(1).name("Updated Comic").build();

        // Act
        Optional<ComicItem> updated = service.updateComic(1, _ -> updatedComic);

        // Assert
        assertThat(updated.isPresent()).isTrue();
        assertThat(updated.get().getName()).isEqualTo("Updated Comic");
        verify(configFacade).saveComicConfig(any());
    }

    @Test
    void updateComicPassesTheCurrentComicAndSavesOnlyAChange() {
        assertThat(service.updateComic(1, current -> current)).contains(testComic);
        verify(configFacade, never()).saveComicConfig(any());

        service.updateComic(1, current -> current.toBuilder().author("First").build());
        service.updateComic(1, current -> current.toBuilder().description("Second").build());

        ComicItem saved = service.getComic(1).orElseThrow();
        assertThat(saved.getAuthor()).isEqualTo("First");
        assertThat(saved.getDescription()).isEqualTo("Second");
        assertThat(service.updateComic(999, current -> current)).isEmpty();
    }

    void deleteComicReportsTheRealOutcome(boolean filesDeleted, boolean configSaved, boolean expected, boolean stillListed) {
        when(storageFacade.deleteComic(ComicIdentifier.from(testComic))).thenReturn(filesDeleted);
        if (filesDeleted) {
            when(configFacade.saveComicConfig(any())).thenReturn(configSaved);
        }

        assertThat(service.deleteComic(1)).isEqualTo(expected);

        assertThat(service.getComic(1).isPresent()).isEqualTo(stillListed);
        assertThat(configFacade.loadComicConfig().getItems().containsKey(1)).isEqualTo(stillListed);
    }

    @Test
    void aFailedDeleteKeepsAnEditMadeMeanwhile() {
        when(configFacade.saveComicConfig(any())).thenReturn(true).thenReturn(false);
        when(storageFacade.deleteComic(any(ComicIdentifier.class))).thenAnswer(_ -> {
            service.updateComic(1, current -> current.toBuilder().author("Edited").build());
            return true;
        });

        assertThat(service.deleteComic(1)).isFalse();

        assertThat(configFacade.loadComicConfig().getItems().get(1).getAuthor()).isEqualTo("Edited");
    }

    @Test
    void shouldNotDeleteComicIfNotFound() {
        // Act
        boolean deleted = service.deleteComic(999);

        // Assert
        assertThat(deleted).isFalse();
        verify(storageFacade, never()).deleteComic(any(ComicIdentifier.class));
        verify(configFacade, never()).saveComicConfig(any());
    }

    @Test
    void everyWriteDropsTheCachedComicList() {
        ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager("comicMetadata");
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("cacheManager", cacheManager);
        ComicRecordService cached = new ComicRecordService(storageFacade, configFacade, beans.getBeanProvider(CacheManager.class));

        cacheManager.getCache("comicMetadata").put("allComics", List.of());
        cached.updateComic(1, _ -> testComic.toBuilder().active(false).build());
        assertThat(cacheManager.getCache("comicMetadata").get("allComics")).isNull();

        cacheManager.getCache("comicMetadata").put("allComics", List.of());
        cached.createComic(ComicItem.builder().name("Another").build());
        assertThat(cacheManager.getCache("comicMetadata").get("allComics")).isNull();

        cacheManager.getCache("comicMetadata").put("allComics", List.of());
        when(storageFacade.deleteComic(any(ComicIdentifier.class))).thenReturn(true);
        when(configFacade.saveComicConfig(any())).thenReturn(true);
        cached.deleteComic(1);
        assertThat(cacheManager.getCache("comicMetadata").get("allComics")).isNull();
    }

    @Test
    void aStoredStripOlderThanTheStartDateCorrectsIt() {
        ComicItem wrong = testComic.toBuilder()
                .oldest(LocalDate.of(2020, 1, 1))
                .sourceStartDate(LocalDate.of(2021, 6, 1))
                .startSource(StartSource.MANUAL)
                .build();

        ComicItem saved = service.updateComic(1, _ -> wrong).orElseThrow();

        assertThat(saved.getSourceStartDate()).isEqualTo(LocalDate.of(2020, 1, 1));
        assertThat(saved.getStartSource()).isEqualTo(StartSource.MANUAL);
    }

    @Test
    void aStartDateBeforeEveryStoredStripIsKept() {
        ComicItem fine = testComic.toBuilder().sourceStartDate(LocalDate.of(1990, 1, 1)).build();

        assertThat(service.updateComic(1, _ -> fine).orElseThrow().getSourceStartDate()).isEqualTo(LocalDate.of(1990, 1, 1));
    }

    @Test
    void refreshComicListKeepsNewDatesInMemoryWithoutRewritingTheConfig() {
        LocalDate newest = LocalDate.now().plusDays(1);
        when(storageFacade.getNewestDateWithComic(ComicIdentifier.from(testComic))).thenReturn(Optional.of(newest));

        service.refreshComicList();

        assertThat(service.getComic(1).orElseThrow().getNewest()).isEqualTo(newest);
        verify(configFacade, never()).saveComicConfig(any());
    }

    @Test
    void refreshComicListSavesTheConfigWhenTheAvatarFlagChanges() {
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(false);

        service.refreshComicList();

        assertThat(service.getComic(1).orElseThrow().isAvatarAvailable()).isFalse();
        verify(configFacade).saveComicConfig(any());
        verify(storageFacade, never()).getAvatar(any(ComicIdentifier.class));
    }
}
