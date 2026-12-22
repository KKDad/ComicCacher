package org.stapledon.engine.storage;

import com.google.gson.Gson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.DuplicateValidationResult;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.service.AnalysisService;
import org.stapledon.common.service.DuplicateValidationService;
import org.stapledon.common.service.ValidationService;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.validation.DuplicateHashCacheService;

import java.io.File;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Integration test for comic index update functionality.
 * Tests the complete flow from saveComicStripWithResult() to index persistence.
 *
 * This test reproduces the bug where files exist on disk but available-dates.json
 * isn't updated after a backend redeployment.
 */
class ComicIndexIntegrationTest {

    @TempDir
    Path tempDir;

    private FileSystemComicStorageFacade storageFacade;
    private ComicIndexService indexService;
    private ImageMetadataRepository metadataRepository;

    private static final int COMIC_ID = 1;
    private static final String COMIC_NAME = "TestComic";
    private static final ComicIdentifier COMIC = new ComicIdentifier(COMIC_ID, COMIC_NAME);

    @BeforeEach
    void setUp() {
        // Real Gson instance with LocalDate adapter
        Gson gson = GsonUtils.createGson();

        // Real cache properties pointing to temp directory
        CacheProperties cacheProperties = CacheProperties.builder()
                .location(tempDir.toAbsolutePath().toString())
                .build();

        // Mock metadata repository (not critical for this test)
        metadataRepository = mock(ImageMetadataRepository.class);
        lenient().when(metadataRepository.saveMetadata(any())).thenReturn(true);

        // Real ComicIndexService - this is what we're testing
        indexService = new ComicIndexService(gson, cacheProperties, Clock.systemDefaultZone());

        // Mock validation services (not critical for this test)
        ValidationService validationService = mock(ValidationService.class);
        lenient().when(validationService.validateWithMinDimensions(any(byte[].class), anyInt(), anyInt()))
                .thenReturn(ImageValidationResult.success(ImageFormat.PNG, 200, 100, 1000));

        DuplicateValidationService duplicateValidationService = mock(DuplicateValidationService.class);
        lenient().when(duplicateValidationService.validateNoDuplicate(anyInt(), anyString(), any(LocalDate.class), any(byte[].class)))
                .thenReturn(DuplicateValidationResult.unique("test-hash"));

        DuplicateHashCacheService hashCacheService = mock(DuplicateHashCacheService.class);

        AnalysisService analysisService = mock(AnalysisService.class);

        // Real FileSystemComicStorageFacade
        storageFacade = new FileSystemComicStorageFacade(
                cacheProperties,
                validationService,
                duplicateValidationService,
                hashCacheService,
                analysisService,
                metadataRepository,
                indexService,
                new StripNumberIndexService(gson, cacheProperties));
    }

    @Test
    void saveComicStrip_shouldUpdateIndex() {
        // Arrange
        LocalDate date = LocalDate.of(2026, 2, 10);
        byte[] imageData = new byte[] { 0x01, 0x02, 0x03, 0x04 };

        // Act - Save a comic strip
        boolean saved = storageFacade.saveComicStripWithResult(COMIC, date, ComicSaveData.builder().imageData(imageData).build()).isSuccess();

        // Assert - File should exist
        assertThat(saved).isTrue();
        assertThat(storageFacade.comicStripExists(COMIC, date)).isTrue();

        // Assert - Index should be updated
        Optional<LocalDate> newest = storageFacade.getNewestDateWithComic(COMIC);
        assertThat(newest).isPresent();
        assertThat(newest.get()).isEqualTo(date);

        // Assert - Index file should exist on disk
        File indexFile = new File(tempDir.toFile(), COMIC_NAME + "/available-dates.json");
        assertThat(indexFile).exists();
    }

    @Test
    void saveMultipleComicStrips_shouldUpdateIndexForEach() {
        // Arrange
        LocalDate date1 = LocalDate.of(2026, 2, 8);
        LocalDate date2 = LocalDate.of(2026, 2, 9);
        LocalDate date3 = LocalDate.of(2026, 2, 10);
        byte[] imageData = new byte[] { 0x01, 0x02, 0x03, 0x04 };

        // Act - Save multiple strips
        assertThat(storageFacade.saveComicStripWithResult(COMIC, date1, ComicSaveData.builder().imageData(imageData).build()).isSuccess()).isTrue();
        assertThat(storageFacade.saveComicStripWithResult(COMIC, date2, ComicSaveData.builder().imageData(imageData).build()).isSuccess()).isTrue();
        assertThat(storageFacade.saveComicStripWithResult(COMIC, date3, ComicSaveData.builder().imageData(imageData).build()).isSuccess()).isTrue();

        // Assert - All files should exist
        assertThat(storageFacade.comicStripExists(COMIC, date1)).isTrue();
        assertThat(storageFacade.comicStripExists(COMIC, date2)).isTrue();
        assertThat(storageFacade.comicStripExists(COMIC, date3)).isTrue();

        // Assert - Index should contain all dates
        assertThat(storageFacade.getOldestDateWithComic(COMIC)).hasValue(date1);
        assertThat(storageFacade.getNewestDateWithComic(COMIC)).hasValue(date3);

        // Assert - Navigation should work
        assertThat(storageFacade.getNextDateWithComic(COMIC, date1)).hasValue(date2);
        assertThat(storageFacade.getNextDateWithComic(COMIC, date2)).hasValue(date3);
        assertThat(storageFacade.getPreviousDateWithComic(COMIC, date3)).hasValue(date2);
        assertThat(storageFacade.getPreviousDateWithComic(COMIC, date2)).hasValue(date1);
    }

    @Test
    void saveComicStrip_shouldPersistIndexAcrossServiceRestart() {
        // Arrange
        LocalDate date1 = LocalDate.of(2026, 2, 9);
        LocalDate date2 = LocalDate.of(2026, 2, 10);
        byte[] imageData = new byte[] { 0x01, 0x02, 0x03, 0x04 };

        // Act - Save first strip
        assertThat(storageFacade.saveComicStripWithResult(COMIC, date1, ComicSaveData.builder().imageData(imageData).build()).isSuccess()).isTrue();

        // Simulate service restart by creating new instances
        // (this mimics what happens when backend is redeployed)
        Gson gson = GsonUtils.createGson();
        CacheProperties cacheProperties = CacheProperties.builder()
                .location(tempDir.toAbsolutePath().toString())
                .build();
        ComicIndexService newIndexService = new ComicIndexService(gson, cacheProperties, Clock.systemDefaultZone());

        ValidationService validationService = mock(ValidationService.class);
        when(validationService.validateWithMinDimensions(any(byte[].class), anyInt(), anyInt()))
                .thenReturn(ImageValidationResult.success(ImageFormat.PNG, 200, 100, 1000));
        DuplicateValidationService duplicateValidationService = mock(DuplicateValidationService.class);
        when(duplicateValidationService.validateNoDuplicate(anyInt(), anyString(), any(LocalDate.class), any(byte[].class)))
                .thenReturn(DuplicateValidationResult.unique("test-hash"));
        DuplicateHashCacheService hashCacheService = mock(DuplicateHashCacheService.class);
        AnalysisService analysisService = mock(AnalysisService.class);

        FileSystemComicStorageFacade newStorageFacade = new FileSystemComicStorageFacade(
                cacheProperties,
                validationService,
                duplicateValidationService,
                hashCacheService,
                analysisService,
                metadataRepository,
                newIndexService,
                new StripNumberIndexService(gson, cacheProperties));

        // Act - Save second strip after "restart"
        assertThat(newStorageFacade.saveComicStripWithResult(COMIC, date2, ComicSaveData.builder().imageData(imageData).build()).isSuccess()).isTrue();

        // Assert - Both files should exist
        assertThat(newStorageFacade.comicStripExists(COMIC, date1)).isTrue();
        assertThat(newStorageFacade.comicStripExists(COMIC, date2)).isTrue();

        // Assert - Index should contain both dates
        assertThat(newStorageFacade.getOldestDateWithComic(COMIC)).hasValue(date1);
        assertThat(newStorageFacade.getNewestDateWithComic(COMIC)).hasValue(date2);

        // This is the CRITICAL assertion that reproduces the bug:
        // After restart, when we save a new file, the index should be updated
        // with BOTH the old date (from disk scan/rebuild) and the new date.
        assertThat(newStorageFacade.getNextDateWithComic(COMIC, date1)).hasValue(date2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Mother Goose & Grimm", "Sherman's Lagoon"})
    void saveComicStrip_withSpecialCharactersInName_shouldKeepFileAndIndexTogether(String name) {
        ComicIdentifier comic = new ComicIdentifier(2, name);
        LocalDate first = LocalDate.of(2026, 9, 20);
        LocalDate second = LocalDate.of(2026, 9, 21);

        assertThat(storageFacade.saveComicStripWithResult(comic, first, ComicSaveData.builder().imageData(new byte[] { 0x01 }).build()).isSuccess()).isTrue();
        assertThat(storageFacade.saveComicStripWithResult(comic, second, ComicSaveData.builder().imageData(new byte[] { 0x02 }).build()).isSuccess()).isTrue();

        assertThat(storageFacade.comicStripExists(comic, first)).isTrue();
        assertThat(storageFacade.comicStripExists(comic, second)).isTrue();
        assertThat(storageFacade.getNewestDateWithComic(comic)).hasValue(second);
        assertThat(new File(tempDir.toFile(), comic.getDirectoryName() + "/available-dates.json")).exists();
        assertThat(new File(tempDir.toFile(), "comic_2")).doesNotExist();
    }
}
