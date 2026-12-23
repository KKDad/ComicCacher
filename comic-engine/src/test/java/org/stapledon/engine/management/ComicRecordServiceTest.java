package org.stapledon.engine.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.stapledon.engine.management.TestComics.NO_CACHE;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicConfig;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.FolderMoveResult;
import org.stapledon.common.dto.StartSource;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ComicStorageFacade;

@ExtendWith(MockitoExtension.class)
class ComicRecordServiceTest {

    @Mock
    private ComicStorageFacade storageFacade;

    @Mock
    private ComicConfigurationService configFacade;

    private final List<Object> events = new ArrayList<>();
    private ComicRecordService service;
    private Comic testComic;

    @BeforeEach
    void setUp() {
        testComic = TestComics.comic();
        when(configFacade.loadComicConfig()).thenReturn(TestComics.config(testComic));
        // Report an avatar for the test comic so refreshComicList() doesn't flag avatarAvailable as stale
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(true);
        service = new ComicRecordService(storageFacade, configFacade, NO_CACHE, events::add);
    }

    @Test
    void shouldGetAllComics() {
        // Act
        List<Comic> comics = service.getAllComics();

        // Assert
        assertThat(comics.size()).isEqualTo(1);
        assertThat(comics.get(0)).isEqualTo(testComic);
    }

    @Test
    void shouldGetAllComicsWithNullNames() {
        // Arrange - Create a comic config with null name comic
        ComicConfig comicConfig = new ComicConfig();
        Map<Integer, Comic> items = new ConcurrentHashMap<>();

        // Normal comic
        Comic normalComic = Comic.builder().id(1).name("B Comic") // B will sort after A but before C
                .build();

        // Comic with null name
        Comic nullNameComic = Comic.builder().id(2).name(null).build();

        // Another normal comic
        Comic anotherComic = Comic.builder().id(3).name("C Comic").build();

        // Yet another normal comic
        Comic yetAnotherComic = Comic.builder().id(4).name("A Comic").build();

        // Add comics to the map
        items.put(normalComic.getId(), normalComic);
        items.put(nullNameComic.getId(), nullNameComic);
        items.put(anotherComic.getId(), anotherComic);
        items.put(yetAnotherComic.getId(), yetAnotherComic);
        comicConfig.setItems(items);

        when(configFacade.loadComicConfig()).thenReturn(comicConfig);

        // Create a new instance with our test data
        ComicRecordService testService = new ComicRecordService(storageFacade, configFacade, NO_CACHE, _ -> { });

        // Act
        List<Comic> comics = testService.getAllComics();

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
        Optional<Comic> comic = service.getComic(1);

        // Assert
        assertThat(comic.isPresent()).isTrue();
        assertThat(comic.get()).isEqualTo(testComic);
    }

    @Test
    void shouldReturnEmptyWhenComicNotFound() {
        // Act
        Optional<Comic> comic = service.getComic(999);

        // Assert
        assertThat(comic.isPresent()).isFalse();
    }

    @Test
    void shouldHandleComicWithNullName() {
        // Arrange - create comic with null name
        Comic nullNameComic = Comic.builder().id(123).name(null).build();

        // Add to comic config
        ComicConfig comicConfig = new ComicConfig();
        Map<Integer, Comic> items = new ConcurrentHashMap<>();
        items.put(nullNameComic.getId(), nullNameComic);
        comicConfig.setItems(items);

        when(configFacade.loadComicConfig()).thenReturn(comicConfig);

        // Create an instance with our null-name comic
        ComicRecordService nullNameService = new ComicRecordService(storageFacade, configFacade, NO_CACHE, _ -> { });

        // Act and Assert - this shouldn't throw an NPE
        assertThat(nullNameService.getAllComics().size()).isEqualTo(1);
        assertThat(nullNameService.getComic(123).get()).isEqualTo(nullNameComic);
    }

    @Test
    void shouldCreateComic() {
        // Arrange
        Comic newComic = Comic.builder().id(2).name("New Comic").build();

        // Act
        Optional<Comic> created = service.createComic(newComic);

        // Assert
        assertThat(created.isPresent()).isTrue();
        assertThat(created.get()).isEqualTo(newComic);
        verify(configFacade).saveComicConfig(any());
    }

    @Test
    void shouldNotCreateComicIfAlreadyExists() {
        // Act
        Optional<Comic> created = service.createComic(testComic);

        // Assert
        assertThat(created.isPresent()).isFalse();
        verify(configFacade, never()).saveComicConfig(any());
    }

    @Test
    void createComicAssignsTheNextId() {
        Comic first = service.createComic(Comic.builder().name("New One").build()).orElseThrow();
        Comic second = service.createComic(Comic.builder().name("New Two").build()).orElseThrow();
        assertThat(events).containsExactly(new ComicIdFreedEvent(first.getId()), new ComicIdFreedEvent(second.getId()));

        assertThat(first.getId()).isEqualTo(2);
        assertThat(second.getId()).isEqualTo(3);
        assertThat(service.getComic(3)).contains(second);
    }

    @Test
    void createComicRefusesATakenExplicitId() {
        assertThat(service.createComic(Comic.builder().id(1).name("Clash").build())).isEmpty();
    }

    @Test
    void concurrentCreatesGetDistinctIds() throws InterruptedException {
        int perThread = 25;
        Set<Integer> ids = ConcurrentHashMap.newKeySet();
        Runnable creator = () -> {
            for (int i = 0; i < perThread; i++) {
                service.createComic(Comic.builder().name(Thread.currentThread().getName() + i).build()).ifPresent(c -> ids.add(c.getId()));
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
        Comic updatedComic = Comic.builder().id(1).name("Updated Comic").build();

        // Act
        Optional<Comic> updated = service.updateComic(1, _ -> updatedComic);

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

        Comic saved = service.getComic(1).orElseThrow();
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
        assertThat(events).isEqualTo(expected ? List.of(new ComicIdFreedEvent(1)) : List.of());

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
        ComicRecordService cached = new ComicRecordService(storageFacade, configFacade, beans.getBeanProvider(CacheManager.class), _ -> { });

        cacheManager.getCache("comicMetadata").put("allComics", List.of());
        cached.updateComic(1, _ -> testComic.toBuilder().active(false).build());
        assertThat(cacheManager.getCache("comicMetadata").get("allComics")).isNull();

        cacheManager.getCache("comicMetadata").put("allComics", List.of());
        cached.createComic(Comic.builder().name("Another").build());
        assertThat(cacheManager.getCache("comicMetadata").get("allComics")).isNull();

        cacheManager.getCache("comicMetadata").put("allComics", List.of());
        when(storageFacade.deleteComic(any(ComicIdentifier.class))).thenReturn(true);
        when(configFacade.saveComicConfig(any())).thenReturn(true);
        cached.deleteComic(1);
        assertThat(cacheManager.getCache("comicMetadata").get("allComics")).isNull();
    }

    @Test
    void aStoredStripOlderThanTheStartDateCorrectsIt() {
        Comic wrong = testComic.toBuilder()
                .oldest(LocalDate.of(2020, 1, 1))
                .sourceStartDate(LocalDate.of(2021, 6, 1))
                .startSource(StartSource.MANUAL)
                .build();

        Comic saved = service.updateComic(1, _ -> wrong).orElseThrow();

        assertThat(saved.getSourceStartDate()).isEqualTo(LocalDate.of(2020, 1, 1));
        assertThat(saved.getStartSource()).isEqualTo(StartSource.MANUAL);
    }

    @Test
    void aStartDateBeforeEveryStoredStripIsKept() {
        Comic fine = testComic.toBuilder().sourceStartDate(LocalDate.of(1990, 1, 1)).build();

        assertThat(service.updateComic(1, _ -> fine).orElseThrow().getSourceStartDate()).isEqualTo(LocalDate.of(1990, 1, 1));
    }

    @Test
    void refreshComicListKeepsNewDatesInMemoryWithoutRewritingTheConfig() {
        LocalDate newest = LocalDate.now().plusDays(1);
        when(storageFacade.getNewestStripDate(ComicIdentifier.from(testComic))).thenReturn(Optional.of(newest));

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

    private ComicIdentifier renamed() {
        return new ComicIdentifier(testComic.getId(), "New Name");
    }

    private Optional<Comic> rename() {
        return service.editComic(testComic.getId(), current -> current.toBuilder().name("New Name").build());
    }

    @Test
    void editComicMovesTheFolderOfARenamedComic() {
        when(storageFacade.moveComicFolder(ComicIdentifier.from(testComic), renamed())).thenReturn(FolderMoveResult.MOVED);
        when(configFacade.saveComicConfig(any())).thenReturn(true);

        assertThat(rename()).map(Comic::getName).hasValue("New Name");

        assertThat(service.getComic(testComic.getId())).map(Comic::getName).hasValue("New Name");
    }

    @Test
    void editComicLeavesTheFolderWhenItsNameStays() {
        service.editComic(testComic.getId(), current -> current.toBuilder().author("Someone").build());

        verify(storageFacade, never()).moveComicFolder(any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = FolderMoveResult.class, names = {"FAILED", "TARGET_TAKEN"})
    void editComicChangesNothingWhenTheFolderCannotMove(FolderMoveResult result) {
        when(storageFacade.moveComicFolder(any(), any())).thenReturn(result);

        assertThatThrownBy(this::rename).isInstanceOf(ComicRecordService.FolderMoveException.class);

        assertThat(service.getComic(testComic.getId())).hasValue(testComic);
        verify(configFacade, never()).saveComicConfig(any());
    }

    @Test
    void editComicMovesTheFolderBackWhenTheRenameCannotBeSaved() {
        when(storageFacade.moveComicFolder(any(), any())).thenReturn(FolderMoveResult.MOVED);
        when(configFacade.saveComicConfig(any())).thenReturn(false);

        assertThatThrownBy(this::rename).isInstanceOf(ComicRecordService.FolderMoveException.class);

        verify(storageFacade).moveComicFolder(renamed(), ComicIdentifier.from(testComic));
        assertThat(service.getComic(testComic.getId())).hasValue(testComic);
    }

    @Test
    void renameWaitsForAWriteInProgressAndLaterWritesSeeTheNewName() throws Exception {
        when(storageFacade.moveComicFolder(any(), any())).thenReturn(FolderMoveResult.MOVED);
        when(configFacade.saveComicConfig(any())).thenReturn(true);
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);

        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<Optional<String>> write = threads.submit(() -> service.writeToFolder(testComic.getId(), current -> {
                writing.countDown();
                awaitUninterrupted(finish);
                return current.getName();
            }));
            assertThat(writing.await(5, TimeUnit.SECONDS)).isTrue();
            Future<Optional<Comic>> renaming = threads.submit(this::rename);

            assertThatThrownBy(() -> renaming.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            verify(storageFacade, never()).moveComicFolder(any(), any());

            finish.countDown();
            assertThat(write.get(5, TimeUnit.SECONDS)).hasValue(testComic.getName());
            renaming.get(5, TimeUnit.SECONDS);
        }
        assertThat(service.writeToFolder(testComic.getId(), Comic::getName)).hasValue("New Name");
    }

    @Test
    void writeToFolderSkipsAComicThatIsGone() {
        assertThat(service.writeToFolder(99, Comic::getName)).isEmpty();
    }

    private static void awaitUninterrupted(CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
