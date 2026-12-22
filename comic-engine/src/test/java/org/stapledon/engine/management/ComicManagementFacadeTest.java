package org.stapledon.engine.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.dto.ComicConfig;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ComicNavigationResult;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.SaveResult;
import org.stapledon.common.dto.StartSource;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.service.RetrievalStatusService;
import org.stapledon.common.util.Direction;
import org.stapledon.engine.downloader.DownloaderFacade;

@ExtendWith(MockitoExtension.class)
class ComicManagementFacadeTest {

    /** No Spring cache in unit tests: the facade skips eviction. */
    private static final ObjectProvider<CacheManager> NO_CACHE = new StaticListableBeanFactory().getBeanProvider(CacheManager.class);

    @Mock
    private ComicStorageFacade storageFacade;

    @Mock
    private ComicConfigurationService configFacade;

    @Mock
    private DownloaderFacade downloaderFacade;

    @Mock
    private RetrievalStatusService retrievalStatusService;

    private ComicManagementFacade facade;
    private ComicItem testComic;
    private final byte[] testImageData = "test image data".getBytes();

    @BeforeEach
    void setUp() {
        // Create test comic item
        testComic = ComicItem.builder().id(1).name("Test Comic").author("Test Author").description("Test Description")
                .newest(LocalDate.now().minusDays(1)).oldest(LocalDate.now().minusDays(30))
                .enabled(true).avatarAvailable(true).source("gocomics").sourceIdentifier("testcomic").build();

        // Create test comic config
        ComicConfig comicConfig = new ComicConfig();
        Map<Integer, ComicItem> items = new ConcurrentHashMap<>();
        items.put(testComic.getId(), testComic);
        comicConfig.setItems(items);

        // Configure the minimal mocks needed for basic setup
        when(configFacade.loadComicConfig()).thenReturn(comicConfig);
        // Report an avatar for the test comic so refreshComicList() doesn't flag avatarAvailable as stale
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(true);

        // Initialize facade with a synchronous executor so per-source threading runs inline in tests
        facade = new ComicManagementFacade(storageFacade, configFacade, downloaderFacade,
                retrievalStatusService, Runnable::run, Clock.systemDefaultZone(), NO_CACHE);
    }

    @Test
    void shouldGetAllComics() {
        // Act
        List<ComicItem> comics = facade.getAllComics();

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

        // Create new facade instance with our test data
        ComicManagementFacade testFacade = new ComicManagementFacade(storageFacade, configFacade, downloaderFacade,
                Mockito.mock(org.stapledon.common.service.RetrievalStatusService.class), Runnable::run, Clock.systemDefaultZone(), NO_CACHE);

        // Act
        List<ComicItem> comics = testFacade.getAllComics();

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
        Optional<ComicItem> comic = facade.getComic(1);

        // Assert
        assertThat(comic.isPresent()).isTrue();
        assertThat(comic.get()).isEqualTo(testComic);
    }

    @Test
    void shouldReturnEmptyWhenComicNotFound() {
        // Act
        Optional<ComicItem> comic = facade.getComic(999);

        // Assert
        assertThat(comic.isPresent()).isFalse();
    }

    @Test
    void shouldGetComicByName() {
        // Act
        Optional<ComicItem> comic = facade.getComicByName("Test Comic");

        // Assert
        assertThat(comic.isPresent()).isTrue();
        assertThat(comic.get()).isEqualTo(testComic);
    }

    @Test
    void shouldReturnEmptyWhenComicNameIsNull() {
        // Act
        Optional<ComicItem> comic = facade.getComicByName(null);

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

        // Create new facade with our null-name comic
        ComicManagementFacade nullNameFacade = new ComicManagementFacade(storageFacade, configFacade, downloaderFacade,
                Mockito.mock(org.stapledon.common.service.RetrievalStatusService.class), Runnable::run, Clock.systemDefaultZone(), NO_CACHE);

        // Act and Assert - this shouldn't throw an NPE
        assertThat(nullNameFacade.getAllComics().size()).isEqualTo(1);
        assertThat(nullNameFacade.getComic(123).get()).isEqualTo(nullNameComic);
        assertThat(nullNameFacade.getComicByName("AnyName").stream().count()).isEqualTo(0);
    }

    @Test
    void shouldCreateComic() {
        // Arrange
        ComicItem newComic = ComicItem.builder().id(2).name("New Comic").build();

        // Act
        Optional<ComicItem> created = facade.createComic(newComic);

        // Assert
        assertThat(created.isPresent()).isTrue();
        assertThat(created.get()).isEqualTo(newComic);
        verify(configFacade).saveComicConfig(any());
    }

    @Test
    void shouldNotCreateComicIfAlreadyExists() {
        // Act
        Optional<ComicItem> created = facade.createComic(testComic);

        // Assert
        assertThat(created.isPresent()).isFalse();
        verify(configFacade, never()).saveComicConfig(any());
    }

    @Test
    void shouldUpdateComic() {
        // Arrange
        ComicItem updatedComic = ComicItem.builder().id(1).name("Updated Comic").build();

        // Act
        Optional<ComicItem> updated = facade.updateComic(1, _ -> updatedComic);

        // Assert
        assertThat(updated.isPresent()).isTrue();
        assertThat(updated.get().getName()).isEqualTo("Updated Comic");
        verify(configFacade).saveComicConfig(any());
    }

    @Test
    void updateComicPassesTheCurrentComicAndSavesOnlyAChange() {
        assertThat(facade.updateComic(1, current -> current)).contains(testComic);
        verify(configFacade, never()).saveComicConfig(any());

        facade.updateComic(1, current -> current.toBuilder().author("First").build());
        facade.updateComic(1, current -> current.toBuilder().description("Second").build());

        ComicItem saved = facade.getComic(1).orElseThrow();
        assertThat(saved.getAuthor()).isEqualTo("First");
        assertThat(saved.getDescription()).isEqualTo("Second");
        assertThat(facade.updateComic(999, current -> current)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "true, true, true, false",
        // The strips are still there: nothing may change
        "false, true, false, true",
        // comics.json still lists it, so memory must too, or it would come back after a restart
        "true, false, false, true"
    })
    void deleteComicReportsTheRealOutcome(boolean filesDeleted, boolean configSaved, boolean expected, boolean stillListed) {
        when(storageFacade.deleteComic(ComicIdentifier.from(testComic))).thenReturn(filesDeleted);
        if (filesDeleted) {
            when(configFacade.saveComicConfig(any())).thenReturn(configSaved);
        }

        assertThat(facade.deleteComic(1)).isEqualTo(expected);

        assertThat(facade.getComic(1).isPresent()).isEqualTo(stillListed);
        assertThat(configFacade.loadComicConfig().getItems().containsKey(1)).isEqualTo(stillListed);
    }

    @Test
    void aFailedDeleteKeepsAnEditMadeMeanwhile() {
        when(configFacade.saveComicConfig(any())).thenReturn(true).thenReturn(false);
        when(storageFacade.deleteComic(any(ComicIdentifier.class))).thenAnswer(_ -> {
            facade.updateComic(1, current -> current.toBuilder().author("Edited").build());
            return true;
        });

        assertThat(facade.deleteComic(1)).isFalse();

        assertThat(configFacade.loadComicConfig().getItems().get(1).getAuthor()).isEqualTo("Edited");
    }

    @Test
    void shouldNotDeleteComicIfNotFound() {
        // Act
        boolean deleted = facade.deleteComic(999);

        // Assert
        assertThat(deleted).isFalse();
        verify(storageFacade, never()).deleteComic(any(ComicIdentifier.class));
        verify(configFacade, never()).saveComicConfig(any());
    }

    @Test
    void shouldGetComicStripInForwardDirection() {
        // Arrange
        LocalDate oldestDate = LocalDate.now().minusDays(30);
        ImageDto imageDto = new ImageDto();

        when(storageFacade.getOldestDateWithComic(any(ComicIdentifier.class))).thenReturn(Optional.of(oldestDate));
        when(storageFacade.getComicStripInfo(any(ComicIdentifier.class), eq(oldestDate))).thenReturn(Optional.of(imageDto));

        // Act
        ComicNavigationResult result = facade.getComicStrip(1, Direction.FORWARD);

        // Assert
        assertThat(result.isFound()).isTrue();
        assertThat(result.getImage()).isNotNull();
        assertThat(result.getImage()).isEqualTo(imageDto);
    }

    @Test
    void shouldGetComicStripInBackwardDirection() {
        // Arrange
        LocalDate newestDate = LocalDate.now();
        ImageDto imageDto = new ImageDto();

        when(storageFacade.getNewestDateWithComic(any(ComicIdentifier.class))).thenReturn(Optional.of(newestDate));
        when(storageFacade.getComicStripInfo(any(ComicIdentifier.class), eq(newestDate))).thenReturn(Optional.of(imageDto));

        // Act
        ComicNavigationResult result = facade.getComicStrip(1, Direction.BACKWARD);

        // Assert
        assertThat(result.isFound()).isTrue();
        assertThat(result.getImage()).isNotNull();
        assertThat(result.getImage()).isEqualTo(imageDto);
    }

    @Test
    void shouldGetComicStripFromDate() {
        // Arrange
        LocalDate from = LocalDate.now().minusDays(15);
        LocalDate next = LocalDate.now().minusDays(14);
        ImageDto imageDto = new ImageDto();

        when(storageFacade.getNextDateWithComic(any(ComicIdentifier.class), eq(from))).thenReturn(Optional.of(next));
        when(storageFacade.getComicStripInfo(any(ComicIdentifier.class), eq(next))).thenReturn(Optional.of(imageDto));

        // Act
        ComicNavigationResult result = facade.getComicStrip(1, Direction.FORWARD, from);

        // Assert
        assertThat(result.isFound()).isTrue();
        assertThat(result.getImage()).isNotNull();
        assertThat(result.getImage()).isEqualTo(imageDto);
    }

    @Test
    void shouldGetComicStripOnDate() {
        // Arrange
        LocalDate date = LocalDate.now();
        ImageDto imageDto = new ImageDto();

        when(storageFacade.getComicStrip(any(ComicIdentifier.class), eq(date))).thenReturn(Optional.of(imageDto));

        // Act
        Optional<ImageDto> result = facade.getComicStripOnDate(1, date);

        // Assert
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get()).isEqualTo(imageDto);
    }

    @Test
    void shouldGetAvatar() {
        // Arrange
        ImageDto imageDto = new ImageDto();

        when(storageFacade.getAvatar(any(ComicIdentifier.class))).thenReturn(Optional.of(imageDto));

        // Act
        Optional<ImageDto> result = facade.getAvatar(1);

        // Assert
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get()).isEqualTo(imageDto);
    }

    @Test
    void shouldUpdateAllComics() {
        // Arrange
        ComicDownloadRequest request = ComicDownloadRequest.builder().comicId(1).comicName("Test Comic")
                .source("gocomics").sourceIdentifier("testcomic").date(LocalDate.now()).build();

        ComicDownloadResult result = ComicDownloadResult.builder().request(request).successful(true)
                .imageData(testImageData).build();

        // Mock: comic doesn't exist on disk yet
        when(storageFacade.comicStripExists(any(ComicIdentifier.class), any())).thenReturn(false);

        // Mock: download succeeds
        when(downloaderFacade.downloadComic(any())).thenReturn(result);

        // Mock: save succeeds
        when(storageFacade.saveComicStripWithResult(any(ComicIdentifier.class), any(), any(ComicSaveData.class)))
                .thenReturn(SaveResult.saved());

        // Act
        boolean updated = facade.updateAllComics();

        // Assert
        assertThat(updated).isTrue();
        verify(storageFacade).comicStripExists(any(ComicIdentifier.class), any());
        verify(downloaderFacade).downloadComic(any());
        verify(storageFacade).saveComicStripWithResult(any(ComicIdentifier.class), any(),
                argThat((ComicSaveData data) -> data.imageData() == testImageData));
        verify(configFacade).saveComicConfig(any());
    }

    @Test
    void shouldUpdateSingleComic() {
        // Arrange
        ComicDownloadResult result = ComicDownloadResult.builder().request(ComicDownloadRequest.builder().build())
                .successful(true).imageData(testImageData).build();

        when(downloaderFacade.downloadComic(any())).thenReturn(result);
        when(storageFacade.saveComicStripWithResult(any(ComicIdentifier.class), any(), any(ComicSaveData.class)))
                .thenReturn(SaveResult.saved());

        // Act
        boolean updated = facade.updateComic(1);

        // Assert
        assertThat(updated).isTrue();
        verify(downloaderFacade).downloadComic(any());
        verify(storageFacade).saveComicStripWithResult(any(ComicIdentifier.class), any(),
                argThat((ComicSaveData data) -> data.imageData() == testImageData));
        verify(configFacade).saveComicConfig(any());
    }

    @Test
    void updateComicReturnsFalseWhenDownloadFails() {
        ComicDownloadResult failed = ComicDownloadResult.failure(ComicDownloadRequest.builder().build(), "HTTP 503");
        when(downloaderFacade.downloadComic(any())).thenReturn(failed);

        // The interface promises false on failure; this used to return true regardless
        assertThat(facade.updateComic(1)).isFalse();
        verify(storageFacade, never()).saveComicStripWithResult(any(ComicIdentifier.class), any(), any(ComicSaveData.class));
    }

    @Test
    void updateComicsForDateStopsASourceAfterThreeBlockedInARow() {
        LocalDate date = LocalDate.of(2026, 10, 8);
        ComicConfig comicConfig = new ComicConfig();
        Map<Integer, ComicItem> items = new ConcurrentHashMap<>();
        for (int id = 1; id <= 5; id++) {
            items.put(id, testComic.toBuilder().id(id).name("Comic " + id).sourceIdentifier("comic" + id).build());
        }
        comicConfig.setItems(items);
        when(configFacade.loadComicConfig()).thenReturn(comicConfig);
        when(downloaderFacade.downloadComic(any())).thenAnswer(invocation -> ComicDownloadResult.failure(invocation.getArgument(0),
                "Blocked (HTTP 403)", ComicDownloadResult.FailureKind.BLOCKED, 403));

        List<ComicDownloadResult> results = facade.updateComicsForDate(date, null);

        assertThat(results).hasSize(3).allMatch(ComicDownloadResult::isBlocked);
        verify(downloaderFacade, times(3)).downloadComic(any());
    }

    @Test
    void updateComicsForDateRethrowsSoTheBatchStepFails() {
        when(configFacade.loadComicConfig()).thenThrow(new IllegalStateException("config unreadable"));

        // It used to log and return an empty list, so ComicDownloadJob finished COMPLETED having downloaded nothing
        assertThatThrownBy(() -> facade.updateComicsForDate(LocalDate.of(2026, 9, 24), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2026-09-24")
                .hasRootCauseMessage("config unreadable");
        assertThat(facade.updateAllComics()).isFalse();
    }

    @Test
    void shouldRecordStorageErrorWhenSaveFails() {
        // Arrange
        ComicDownloadResult result = ComicDownloadResult.builder().request(ComicDownloadRequest.builder().build())
                .successful(true).imageData(testImageData).build();

        when(downloaderFacade.downloadComic(any())).thenReturn(result);
        when(storageFacade.saveComicStripWithResult(any(ComicIdentifier.class), any(), any(ComicSaveData.class)))
                .thenReturn(SaveResult.ioError("disk full"));

        // Act
        facade.updateComic(1);

        // Assert - the downloader's SUCCESS record is replaced with STORAGE_ERROR, and newest is not advanced
        ArgumentCaptor<ComicRetrievalRecord> record = ArgumentCaptor.forClass(ComicRetrievalRecord.class);
        verify(retrievalStatusService).recordRetrievalResult(record.capture());
        assertThat(record.getValue().getComicName()).isEqualTo("Test Comic");
        assertThat(record.getValue().getStatus()).isEqualTo(ComicRetrievalStatus.STORAGE_ERROR);
        assertThat(record.getValue().getErrorMessage()).contains("disk full");
        verify(configFacade, never()).saveComicConfig(any());
    }

    // Moved the reconcile test to a separate test class to avoid
    // UnnecessaryStubbingException
    // See ComicManagementFacadeReconcileTest.java

    @Test
    void shouldPurgeOldImages() {
        // Arrange
        when(storageFacade.purgeOldImages(any(ComicIdentifier.class), anyInt())).thenReturn(true);

        // Act
        boolean purged = facade.purgeOldImages(7);

        // Assert
        assertThat(purged).isTrue();
        verify(storageFacade).purgeOldImages(any(ComicIdentifier.class), eq(7));
    }

    @Test
    void shouldGetNewestDateWithComic() {
        // Arrange
        LocalDate newest = LocalDate.now();
        when(storageFacade.getNewestDateWithComic(any(ComicIdentifier.class))).thenReturn(Optional.of(newest));

        // Act
        Optional<LocalDate> result = facade.getNewestDateWithComic(1);

        // Assert
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get()).isEqualTo(newest);
    }

    @Test
    void shouldGetOldestDateWithComic() {
        // Arrange
        LocalDate oldest = LocalDate.now().minusDays(30);
        when(storageFacade.getOldestDateWithComic(any(ComicIdentifier.class))).thenReturn(Optional.of(oldest));

        // Act
        Optional<LocalDate> result = facade.getOldestDateWithComic(1);

        // Assert
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get()).isEqualTo(oldest);
    }

    // =========================================================================
    // getStripWindow
    // =========================================================================

    @Test
    void shouldGetStripWindowCenteredOnDate() {
        // Arrange: center date with one before and one after
        LocalDate center = LocalDate.of(2026, 3, 15);
        LocalDate before = center.minusDays(1);
        LocalDate after = center.plusDays(1);
        ImageDto img = ImageDto.builder().mimeType("image/png").build();
        ComicIdentifier id = ComicIdentifier.from(testComic);

        when(storageFacade.getPreviousDateWithComic(id, center)).thenReturn(Optional.of(before));
        when(storageFacade.getNextDateWithComic(id, center)).thenReturn(Optional.of(after));

        // Navigation for each date
        when(storageFacade.getComicStripInfo(id, before)).thenReturn(Optional.of(img));
        when(storageFacade.getPreviousDateWithComic(id, before)).thenReturn(Optional.empty());
        when(storageFacade.getNextDateWithComic(id, before)).thenReturn(Optional.of(center));

        when(storageFacade.getComicStripInfo(id, center)).thenReturn(Optional.of(img));
        when(storageFacade.getNextDateWithComic(id, after)).thenReturn(Optional.empty());

        when(storageFacade.getComicStripInfo(id, after)).thenReturn(Optional.of(img));
        when(storageFacade.getPreviousDateWithComic(id, after)).thenReturn(Optional.of(center));

        // Act
        List<ComicNavigationResult> results = facade.getStripWindow(1, center, 1, 1);

        // Assert
        assertThat(results).hasSize(3);
        assertThat(results.get(0).isFound()).isTrue();
        assertThat(results.get(1).isFound()).isTrue();
        assertThat(results.get(2).isFound()).isTrue();
    }

    @Test
    void shouldGetStripWindowAtBoundary() {
        // Arrange: center date is the oldest — no "before" dates
        LocalDate center = LocalDate.of(2026, 3, 15);
        LocalDate after = center.plusDays(1);
        ImageDto img = ImageDto.builder().mimeType("image/png").build();
        ComicIdentifier id = ComicIdentifier.from(testComic);

        when(storageFacade.getPreviousDateWithComic(id, center)).thenReturn(Optional.empty());
        when(storageFacade.getNextDateWithComic(id, center)).thenReturn(Optional.of(after));

        when(storageFacade.getComicStripInfo(id, center)).thenReturn(Optional.of(img));
        when(storageFacade.getNextDateWithComic(id, after)).thenReturn(Optional.empty());

        when(storageFacade.getComicStripInfo(id, after)).thenReturn(Optional.of(img));
        when(storageFacade.getPreviousDateWithComic(id, after)).thenReturn(Optional.of(center));

        // Act — request 3 before but only center + after available
        List<ComicNavigationResult> results = facade.getStripWindow(1, center, 3, 3);

        // Assert
        assertThat(results).hasSize(2);
    }

    @Test
    void shouldGetStripWindowCenterOnlyWhenBeforeAndAfterAreZero() {
        LocalDate center = LocalDate.of(2026, 3, 15);
        ImageDto img = ImageDto.builder().mimeType("image/png").build();
        ComicIdentifier id = ComicIdentifier.from(testComic);

        when(storageFacade.getComicStripInfo(id, center)).thenReturn(Optional.of(img));
        when(storageFacade.getPreviousDateWithComic(id, center)).thenReturn(Optional.empty());
        when(storageFacade.getNextDateWithComic(id, center)).thenReturn(Optional.empty());

        List<ComicNavigationResult> results = facade.getStripWindow(1, center, 0, 0);

        assertThat(results).hasSize(1);
        assertThat(results.getFirst().isFound()).isTrue();
    }

    @Test
    void shouldHandleAsymmetricStripWindow() {
        // Many dates available before, none after
        LocalDate center = LocalDate.of(2026, 3, 15);
        LocalDate before1 = center.minusDays(1);
        LocalDate before2 = center.minusDays(2);
        ImageDto img = ImageDto.builder().mimeType("image/png").build();
        ComicIdentifier id = ComicIdentifier.from(testComic);

        when(storageFacade.getPreviousDateWithComic(id, center)).thenReturn(Optional.of(before1));
        when(storageFacade.getPreviousDateWithComic(id, before1)).thenReturn(Optional.of(before2));
        when(storageFacade.getPreviousDateWithComic(id, before2)).thenReturn(Optional.empty());
        when(storageFacade.getNextDateWithComic(id, center)).thenReturn(Optional.empty());

        when(storageFacade.getComicStripInfo(id, before2)).thenReturn(Optional.of(img));
        when(storageFacade.getNextDateWithComic(id, before2)).thenReturn(Optional.of(before1));

        when(storageFacade.getComicStripInfo(id, before1)).thenReturn(Optional.of(img));
        when(storageFacade.getNextDateWithComic(id, before1)).thenReturn(Optional.of(center));
        when(storageFacade.getPreviousDateWithComic(id, before1)).thenReturn(Optional.of(before2));

        when(storageFacade.getComicStripInfo(id, center)).thenReturn(Optional.of(img));

        List<ComicNavigationResult> results = facade.getStripWindow(1, center, 5, 5);

        assertThat(results).hasSize(3);
    }

    @Test
    void shouldReturnEmptyStripWindowForUnknownComic() {
        List<ComicNavigationResult> results = facade.getStripWindow(999, LocalDate.now(), 5, 5);

        assertThat(results).isEmpty();
    }

    // =========================================================================
    // getRandomDate
    // =========================================================================

    @Test
    void shouldGetRandomDateForComic() {
        // Arrange
        List<LocalDate> dates = List.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 3, 1));
        when(storageFacade.getAvailableDates(ComicIdentifier.from(testComic))).thenReturn(dates);

        // Act
        Optional<LocalDate> result = facade.getRandomDate(1);

        // Assert
        assertThat(result).isPresent();
        assertThat(dates).contains(result.get());
    }

    @Test
    void shouldReturnEmptyRandomDateForEmptyComic() {
        when(storageFacade.getAvailableDates(ComicIdentifier.from(testComic))).thenReturn(List.of());

        Optional<LocalDate> result = facade.getRandomDate(1);

        assertThat(result).isEmpty();
    }

    @Test
    void shouldReturnEmptyRandomDateForUnknownComic() {
        Optional<LocalDate> result = facade.getRandomDate(999);

        assertThat(result).isEmpty();
    }

    @Test
    void shouldReturnSingleDateWhenOnlyOneAvailable() {
        LocalDate onlyDate = LocalDate.of(2026, 6, 1);
        when(storageFacade.getAvailableDates(ComicIdentifier.from(testComic))).thenReturn(List.of(onlyDate));

        Optional<LocalDate> result = facade.getRandomDate(1);

        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(onlyDate);
    }

    // =========================================================================
    // Navigation
    // =========================================================================

    @Test
    void shouldNavigateBackwardConsecutively() {
        // Arrange: 3 days of comics
        LocalDate today = LocalDate.now();
        LocalDate yesterday = today.minusDays(1);
        LocalDate dayBeforeYesterday = today.minusDays(2);

        ImageDto img2 = ImageDto.builder().imageDate(yesterday).build();
        ImageDto img3 = ImageDto.builder().imageDate(dayBeforeYesterday).build();

        // 1. From today, previous is yesterday
        when(storageFacade.getPreviousDateWithComic(any(ComicIdentifier.class), eq(today)))
                .thenReturn(Optional.of(yesterday));
        when(storageFacade.getComicStripInfo(any(ComicIdentifier.class), eq(yesterday))).thenReturn(Optional.of(img2));

        // 2. From yesterday, previous is dayBeforeYesterday
        when(storageFacade.getPreviousDateWithComic(any(ComicIdentifier.class), eq(yesterday)))
                .thenReturn(Optional.of(dayBeforeYesterday));
        when(storageFacade.getComicStripInfo(any(ComicIdentifier.class), eq(dayBeforeYesterday)))
                .thenReturn(Optional.of(img3));

        // Act & Assert
        // First navigation back
        ComicNavigationResult res1 = facade.getComicStrip(1, Direction.BACKWARD, today);
        assertThat(res1.isFound()).isTrue();
        assertThat(res1.getCurrentDate()).isEqualTo(yesterday);

        // Second navigation back
        ComicNavigationResult res2 = facade.getComicStrip(1, Direction.BACKWARD, yesterday);
        assertThat(res2.isFound()).isTrue();
        assertThat(res2.getCurrentDate()).isEqualTo(dayBeforeYesterday);
    }

    // =========================================================================
    // Writes: ids, locking, cache, start correction
    // =========================================================================

    @Test
    void createComicAssignsTheNextId() {
        ComicItem first = facade.createComic(ComicItem.builder().name("New One").build()).orElseThrow();
        ComicItem second = facade.createComic(ComicItem.builder().name("New Two").build()).orElseThrow();

        assertThat(first.getId()).isEqualTo(2);
        assertThat(second.getId()).isEqualTo(3);
        assertThat(facade.getComic(3)).contains(second);
    }

    @Test
    void createComicRefusesATakenExplicitId() {
        assertThat(facade.createComic(ComicItem.builder().id(1).name("Clash").build())).isEmpty();
    }

    @Test
    void concurrentCreatesGetDistinctIds() throws InterruptedException {
        int perThread = 25;
        Set<Integer> ids = ConcurrentHashMap.newKeySet();
        Runnable creator = () -> {
            for (int i = 0; i < perThread; i++) {
                facade.createComic(ComicItem.builder().name(Thread.currentThread().getName() + i).build()).ifPresent(c -> ids.add(c.getId()));
            }
        };
        Thread a = new Thread(creator, "a");
        Thread b = new Thread(creator, "b");
        a.start();
        b.start();
        a.join();
        b.join();

        assertThat(ids).hasSize(2 * perThread);
        assertThat(facade.getAllComics()).hasSize(1 + 2 * perThread);
    }

    @Test
    void everyWriteDropsTheCachedComicList() {
        ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager("comicMetadata");
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("cacheManager", cacheManager);
        ComicManagementFacade cached = new ComicManagementFacade(storageFacade, configFacade, downloaderFacade, retrievalStatusService, Runnable::run, Clock.systemDefaultZone(),
                beans.getBeanProvider(CacheManager.class));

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

        ComicItem saved = facade.updateComic(1, _ -> wrong).orElseThrow();

        assertThat(saved.getSourceStartDate()).isEqualTo(LocalDate.of(2020, 1, 1));
        assertThat(saved.getStartSource()).isEqualTo(StartSource.MANUAL);
    }

    @Test
    void aStartDateBeforeEveryStoredStripIsKept() {
        ComicItem fine = testComic.toBuilder().sourceStartDate(LocalDate.of(1990, 1, 1)).build();

        assertThat(facade.updateComic(1, _ -> fine).orElseThrow().getSourceStartDate()).isEqualTo(LocalDate.of(1990, 1, 1));
    }

    @Test
    void aLowerStoredStripNumberCorrectsTheFirstStrip() {
        ComicItem comic = testComic.toBuilder().firstStripNumber(10).build();

        ComicItem corrected = facade.correctFirstStripNumber(comic, 3);

        assertThat(corrected.getFirstStripNumber()).isEqualTo(3);
        assertThat(corrected.getStartSource()).isEqualTo(StartSource.DETECTED);
        assertThat(facade.correctFirstStripNumber(comic, 12)).isSameAs(comic);
        assertThat(facade.correctFirstStripNumber(comic, null)).isSameAs(comic);
    }

    @Test
    void fetchAvatarSavesItAndMarksItAvailable() {
        ComicItem noAvatar = testComic.toBuilder().avatarAvailable(false).build();
        facade.updateComic(1, _ -> noAvatar);
        byte[] avatar = {1, 2, 3};
        when(downloaderFacade.downloadAvatar(1, "Test Comic", "gocomics", "testcomic")).thenReturn(Optional.of(avatar));
        when(storageFacade.saveAvatar(ComicIdentifier.from(noAvatar), avatar)).thenReturn(true);

        assertThat(facade.fetchAvatar(1)).isTrue();

        assertThat(facade.getComic(1).orElseThrow().isAvatarAvailable()).isTrue();
    }

    @Test
    void fetchAvatarForAnUnknownComicDoesNothing() {
        assertThat(facade.fetchAvatar(42)).isFalse();
        verify(downloaderFacade, never()).downloadAvatar(anyInt(), any(), any(), any());
    }

    @Test
    void refreshComicListKeepsNewDatesInMemoryWithoutRewritingTheConfig() {
        LocalDate newest = LocalDate.now().plusDays(1);
        when(storageFacade.getNewestDateWithComic(ComicIdentifier.from(testComic))).thenReturn(Optional.of(newest));

        facade.refreshComicList();

        assertThat(facade.getComic(1).orElseThrow().getNewest()).isEqualTo(newest);
        verify(configFacade, never()).saveComicConfig(any());
    }

    @Test
    void refreshComicListSavesTheConfigWhenTheAvatarFlagChanges() {
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(false);

        facade.refreshComicList();

        assertThat(facade.getComic(1).orElseThrow().isAvatarAvailable()).isFalse();
        verify(configFacade).saveComicConfig(any());
        verify(storageFacade, never()).getAvatar(any(ComicIdentifier.class));
    }

    private void givenDownloadedStrip(ComicItem comic, LocalDate date, Integer stripNumber) {
        when(downloaderFacade.downloadComic(any(ComicDownloadRequest.class))).thenAnswer(i -> ComicDownloadResult.successWithMetadata(
                i.getArgument(0), testImageData, null, stripNumber, StripText.NONE));
        when(storageFacade.saveComicStripWithResult(eq(ComicIdentifier.from(comic)), eq(date), any(ComicSaveData.class)))
                .thenReturn(SaveResult.saved());
    }

    @ParameterizedTest
    @CsvSource({
        "2024-03-20, 2024-03-01, 2024-03-20",
        "2024-03-05, 2024-03-01, 2024-03-10",
        "2024-02-01, 2024-02-01, 2024-03-10"
    })
    void downloadComicForDateOnlyWidensTheStoredRange(LocalDate date, LocalDate oldest, LocalDate newest) {
        ComicItem comic = testComic.toBuilder().oldest(LocalDate.of(2024, 3, 1)).newest(LocalDate.of(2024, 3, 10)).build();
        facade.updateComic(1, _ -> comic);
        givenDownloadedStrip(comic, date, null);

        facade.downloadComicForDate(comic, date, true);

        ComicItem saved = facade.getComic(1).orElseThrow();
        assertThat(saved.getOldest()).isEqualTo(oldest);
        assertThat(saved.getNewest()).isEqualTo(newest);
    }

    @Test
    void downloadComicForDateWithAStaleArgumentKeepsNewerStoredValues() {
        ComicItem stale = testComic.toBuilder().oldest(LocalDate.of(2024, 3, 1)).newest(LocalDate.of(2024, 3, 10)).lastStripNumber(5).build();
        ComicItem stored = stale.toBuilder().oldest(LocalDate.of(2024, 1, 1)).newest(LocalDate.of(2024, 6, 1)).lastStripNumber(50).build();
        facade.updateComic(1, _ -> stored);
        LocalDate date = LocalDate.of(2024, 2, 1);
        givenDownloadedStrip(stale, date, 10);

        facade.downloadComicForDate(stale, date, true);

        assertThat(facade.getComic(1).orElseThrow()).isEqualTo(stored);
    }

    @Test
    void downloadComicForDateWritesAnIndexedResultOnce() {
        ComicItem comic = testComic.toBuilder().oldest(LocalDate.of(2024, 3, 1)).newest(LocalDate.of(2024, 3, 10)).lastStripNumber(5).build();
        facade.updateComic(1, _ -> comic);
        Mockito.clearInvocations(configFacade);
        LocalDate date = LocalDate.of(2024, 3, 11);
        givenDownloadedStrip(comic, date, 6);

        facade.downloadComicForDate(comic, date, true);

        verify(configFacade).saveComicConfig(any());
        ComicItem saved = facade.getComic(1).orElseThrow();
        assertThat(saved.getNewest()).isEqualTo(date);
        assertThat(saved.getLastStripNumber()).isEqualTo(6);
    }

    @Test
    void downloadComicForDateWritesNothingWhenNothingChanged() {
        ComicItem comic = testComic.toBuilder().oldest(LocalDate.of(2024, 3, 1)).newest(LocalDate.of(2024, 3, 10)).build();
        facade.updateComic(1, _ -> comic);
        Mockito.clearInvocations(configFacade);
        LocalDate date = LocalDate.of(2024, 3, 5);
        givenDownloadedStrip(comic, date, null);

        facade.downloadComicForDate(comic, date, true);

        verify(configFacade, never()).saveComicConfig(any());
    }

    /** The download paths, each given a snapshot of the comic taken before the download. */
    enum DownloadPath {
        DAILY_RUN,
        INDEXED_DAILY_RUN,
        LATEST_INDEXED,
        INDEXED_STRIP,
        ONE_DATE,
        SINGLE_COMIC
    }

    /** Runs a download of a strip dated {@code date}, doing {@code meanwhile} while the source is answering. */
    private void download(DownloadPath path, LocalDate date, SaveResult saveResult, Runnable meanwhile) {
        facade = new ComicManagementFacade(storageFacade, configFacade, downloaderFacade, retrievalStatusService, Runnable::run,
                Clock.fixed(date.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC), NO_CACHE);
        ComicItem snapshot = facade.getComic(1).orElseThrow();
        boolean indexed = path == DownloadPath.INDEXED_DAILY_RUN || path == DownloadPath.LATEST_INDEXED || path == DownloadPath.INDEXED_STRIP;
        Answer<ComicDownloadResult> answer = _ -> {
            meanwhile.run();
            return ComicDownloadResult.builder().request(ComicDownloadRequest.builder().build()).successful(true).imageData(testImageData)
                    .actualDate(date).stripNumber(indexed ? 7 : null).build();
        };
        when(storageFacade.saveComicStripWithResult(any(ComicIdentifier.class), eq(date), any(ComicSaveData.class))).thenReturn(saveResult);
        switch (path) {
            case DAILY_RUN -> {
                when(downloaderFacade.downloadComic(any())).thenAnswer(answer);
                facade.updateComicsForDate(date);
            }
            case INDEXED_DAILY_RUN -> {
                when(downloaderFacade.isIndexedSource("gocomics")).thenReturn(true);
                when(downloaderFacade.downloadLatestStrip(any())).thenAnswer(answer);
                facade.updateComicsForDate(date);
            }
            case LATEST_INDEXED -> {
                when(downloaderFacade.downloadLatestStrip(any())).thenAnswer(answer);
                facade.downloadLatestIndexedComic(snapshot);
            }
            case INDEXED_STRIP -> {
                when(downloaderFacade.downloadStrip(any(), eq(7))).thenAnswer(answer);
                facade.downloadComicByStripNumber(snapshot, 7);
            }
            case ONE_DATE -> {
                when(downloaderFacade.downloadComic(any())).thenAnswer(answer);
                facade.downloadComicForDate(snapshot, date, true);
            }
            // SINGLE_COMIC
            default -> {
                when(downloaderFacade.downloadComic(any())).thenAnswer(answer);
                facade.updateComic(1);
            }
        }
    }

    @ParameterizedTest
    @EnumSource
    void anEditMadeDuringADownloadIsKept(DownloadPath path) {
        LocalDate date = LocalDate.now().plusDays(1);

        download(path, date, SaveResult.saved(), () -> facade.updateComic(1, current -> current.toBuilder()
                .active(false).author("Edited").sourceStartDate(LocalDate.of(1990, 1, 1)).startSource(StartSource.MANUAL).build()));

        ComicItem saved = facade.getComic(1).orElseThrow();
        assertThat(saved.isActive()).isFalse();
        assertThat(saved.getAuthor()).isEqualTo("Edited");
        assertThat(saved.getSourceStartDate()).isEqualTo(LocalDate.of(1990, 1, 1));
        assertThat(saved.getStartSource()).isEqualTo(StartSource.MANUAL);
        assertThat(saved.getNewest()).isEqualTo(date);
    }

    @ParameterizedTest
    @EnumSource
    void anOlderStripKeepsNewestAndEdits(DownloadPath path) {
        LocalDate date = testComic.getOldest().minusDays(5);

        download(path, date, SaveResult.saved(), () -> facade.updateComic(1, current -> current.toBuilder().author("Edited").build()));

        ComicItem saved = facade.getComic(1).orElseThrow();
        assertThat(saved.getNewest()).isEqualTo(testComic.getNewest());
        assertThat(saved.getOldest()).isEqualTo(date);
        assertThat(saved.getAuthor()).isEqualTo("Edited");
    }

    @ParameterizedTest
    @EnumSource
    void aSkippedDuplicateIsNotRecordedAsAStrip(DownloadPath path) {
        download(path, LocalDate.now().plusDays(1), SaveResult.duplicateSkipped(testComic.getNewest()), () -> { });

        assertThat(facade.getComic(1).orElseThrow().getNewest()).isEqualTo(testComic.getNewest());
        verify(configFacade, never()).saveComicConfig(any());
    }

    @Test
    void aComicDeletedDuringItsDownloadStaysDeleted() {
        ComicItem snapshot = testComic;
        LocalDate date = LocalDate.now();
        when(storageFacade.deleteComic(any(ComicIdentifier.class))).thenReturn(true);
        when(configFacade.saveComicConfig(any())).thenReturn(true);
        when(downloaderFacade.downloadComic(any())).thenAnswer(_ -> {
            facade.deleteComic(1);
            return ComicDownloadResult.success(ComicDownloadRequest.builder().build(), testImageData);
        });

        assertThat(facade.downloadComicForDate(snapshot, date, true)).isEmpty();

        assertThat(facade.getComic(1)).isEmpty();
        verify(storageFacade, never()).saveComicStripWithResult(any(ComicIdentifier.class), any(), any(ComicSaveData.class));
    }

    @Test
    void anEditMadeDuringAFailedAvatarDownloadIsKept() {
        when(downloaderFacade.downloadAvatar(1, "Test Comic", "gocomics", "testcomic")).thenAnswer(_ -> {
            facade.updateComic(1, current -> current.toBuilder().author("Edited").build());
            return Optional.empty();
        });
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(false);

        assertThat(facade.fetchAvatar(1)).isFalse();

        ComicItem saved = facade.getComic(1).orElseThrow();
        assertThat(saved.isAvatarAvailable()).isFalse();
        assertThat(saved.getAuthor()).isEqualTo("Edited");
    }
}
