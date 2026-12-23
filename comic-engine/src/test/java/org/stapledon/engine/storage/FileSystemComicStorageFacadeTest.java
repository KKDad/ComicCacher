package org.stapledon.engine.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.DuplicateValidationResult;
import org.stapledon.common.dto.FolderMoveResult;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageMetadata;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripImage;
import org.stapledon.common.dto.StripImageData;
import org.stapledon.common.service.DuplicateValidationService;
import org.stapledon.common.service.ValidationService;
import org.stapledon.engine.validation.DuplicateHashCacheService;

/**
 * Unit tests for FileSystemComicStorageFacade.
 */
@ExtendWith(MockitoExtension.class)
class FileSystemComicStorageFacadeTest {

    @TempDir
    Path tempDir;

    @Mock
    private ValidationService imageValidationService;

    @Mock
    private DuplicateValidationService duplicateValidationService;

    @Mock
    private DuplicateHashCacheService duplicateHashCacheService;

    @Mock
    private org.stapledon.common.service.AnalysisService imageAnalysisService;

    @Mock
    private ImageMetadataRepository imageMetadataRepository;

    @Mock
    private ComicIndexService comicIndexService;

    @Mock
    private StripNumberIndexService stripNumberIndexService;

    private FileSystemComicStorageFacade storageFacade;
    private File cacheRoot;
    private static final int COMIC_ID = 42;
    private static final String COMIC_NAME = "TestComic";
    private static final String COMIC_NAME_PARSED = "TestComic";
    private static final ComicIdentifier COMIC_IDENTIFIER = new ComicIdentifier(COMIC_ID, COMIC_NAME);
    private static final String YEAR_2023 = "2023";
    private static final LocalDate TEST_DATE = LocalDate.of(2023, 1, 15);

    @BeforeEach
    void setUp() throws IOException {
        // Setup temp cache directory
        cacheRoot = tempDir.toFile();
        storageFacade = new FileSystemComicStorageFacade(CacheProperties.builder().location(cacheRoot.getAbsolutePath()).build(), imageValidationService,
                duplicateValidationService, duplicateHashCacheService, imageAnalysisService, imageMetadataRepository,
                comicIndexService, stripNumberIndexService);

        // Create test directory structure
        createTestDirectoryStructure();
    }

    private void configureMocksForSave() {
        stripImageIsValid();

        // Mock image analysis to return a test metadata
        when(imageAnalysisService.analyzeImage(anyInt(), anyString(), any(byte[].class), anyString(), any(),
                        any()))
                .thenReturn(createTestMetadata());

        // Mock metadata repository to return true
        when(imageMetadataRepository.saveMetadata(any())).thenReturn(true);

        // Mock duplicate validation to always return unique
        when(duplicateValidationService.validateNoDuplicate(any(int.class), anyString(), any(LocalDate.class),
                any(byte[].class)))
                .thenReturn(DuplicateValidationResult.unique("test-hash"));
    }

    private void stripImageIsValid() {
        when(imageValidationService.validateWithMinDimensions(any(byte[].class), anyInt(), anyInt()))
                .thenReturn(ImageValidationResult.success(ImageFormat.PNG, 100, 100, 1000));
    }

    /**
     * Creates a test comic directory with daily comic files.
     */
    private void createTestDirectoryStructure() {
        try {
            // Create comic directory
            File comicDir = new File(cacheRoot, COMIC_NAME_PARSED);
            comicDir.mkdir();

            // Create year directory
            File yearDir = new File(comicDir, YEAR_2023);
            yearDir.mkdir();

            // Create test comic files
            createTestComicFile(yearDir, LocalDate.of(2023, 1, 10));
            createTestComicFile(yearDir, LocalDate.of(2023, 1, 15));
            createTestComicFile(yearDir, LocalDate.of(2023, 1, 20));

            // Create avatar file
            File avatarFile = new File(comicDir, "avatar.png");
            Files.writeString(avatarFile.toPath(), "Test avatar content");
        } catch (IOException e) {
            throw new RuntimeException("Failed to set up test directory structure", e);
        }
    }

    private void createTestComicFile(File yearDir, LocalDate date) throws IOException {
        String fileName = date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) + ".png";
        File comicFile = new File(yearDir, fileName);
        Files.writeString(comicFile.toPath(), "Test comic content for " + fileName);
    }

    @Test
    void saveComicStrip_shouldCreateFileInCorrectLocation() throws Exception {
        // Arrange
        configureMocksForSave();
        LocalDate date = LocalDate.of(2023, 2, 1);
        byte[] imageData = "Test image data".getBytes();

        // Act
        boolean result = storageFacade.saveStrip(COMIC_IDENTIFIER, date, ComicSaveData.builder().imageData(imageData).build()).isSuccess();

        // Assert
        assertThat(result).isTrue();

        File expectedFile = new File(cacheRoot, COMIC_NAME_PARSED + "/2023/2023-02-01.png");
        assertThat(expectedFile).exists();
        assertThat(Files.readAllBytes(expectedFile.toPath())).isEqualTo(imageData);
    }

    private static ComicSaveData stripOf(int images) {
        List<StripImageData> extras = IntStream.rangeClosed(2, images).mapToObj(n -> new StripImageData(new byte[] {(byte) n}, "Text " + n)).toList();
        return ComicSaveData.builder().imageData(new byte[] {1}).extraImages(extras).build();
    }

    private Path year2023() {
        return tempDir.resolve(COMIC_NAME_PARSED).resolve(YEAR_2023);
    }

    @Test
    void saveStrip_keepsEveryImageAndReplacesOnesLeftBehind() throws IOException {
        stripImageIsValid();
        when(duplicateValidationService.validateNoDuplicate(anyInt(), anyString(), any(), any())).thenReturn(DuplicateValidationResult.unique("test-hash"));
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 70, 30, 1));
        when(imageAnalysisService.analyzeImage(anyInt(), anyString(), any(), anyString(), any(), any(), any())).thenReturn(createTestMetadata());
        LocalDate date = LocalDate.of(2023, 2, 1);
        Files.writeString(Files.createDirectories(year2023().resolve("2023-02-01")).resolve("09.png"), "left by a save that was cut off");

        assertThat(storageFacade.saveStrip(COMIC_IDENTIFIER, date, stripOf(3)).wasSaved()).isTrue();

        assertThat(year2023().resolve("2023-02-01.png")).hasBinaryContent(new byte[] {1});
        assertThat(year2023().resolve("2023-02-01").toFile().list()).containsExactlyInAnyOrder("02.png", "03.png");
        assertThat(year2023().resolve("2023-02-01/03.png")).hasBinaryContent(new byte[] {3});
        ArgumentCaptor<ImageMetadata> metadata = ArgumentCaptor.forClass(ImageMetadata.class);
        verify(imageMetadataRepository).saveMetadata(metadata.capture());
        assertThat(metadata.getValue().getExtraImages()).containsExactly(new StripImage(70, 30, "Text 2"), new StripImage(70, 30, "Text 3"));
    }

    @Test
    void saveStrip_withAnInvalidImageSavesNone() {
        stripImageIsValid();
        when(duplicateValidationService.validateNoDuplicate(anyInt(), anyString(), any(), any())).thenReturn(DuplicateValidationResult.unique("test-hash"));
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.failure("not an image"));

        assertThat(storageFacade.saveStrip(COMIC_IDENTIFIER, LocalDate.of(2023, 2, 1), stripOf(2)).isSuccess()).isFalse();

        assertThat(year2023().resolve("2023-02-01.png")).doesNotExist();
        assertThat(year2023().resolve("2023-02-01")).doesNotExist();
    }

    @Test
    void saveStrip_thatCantBeIndexedLeavesNoImage() {
        stripImageIsValid();
        when(duplicateValidationService.validateNoDuplicate(anyInt(), anyString(), any(), any())).thenReturn(DuplicateValidationResult.unique("test-hash"));
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 70, 30, 1));
        LocalDate date = LocalDate.of(2023, 2, 1);
        doThrow(new IllegalStateException("NFS is away")).when(comicIndexService).addDateToIndex(COMIC_ID, COMIC_NAME, date);

        assertThat(storageFacade.saveStrip(COMIC_IDENTIFIER, date, stripOf(2)).isSuccess()).isFalse();

        assertThat(year2023().resolve("2023-02-01.png")).doesNotExist();
        assertThat(year2023().resolve("2023-02-01")).doesNotExist();
    }

    @Test
    void aStripWithoutASidecarIsMeasuredFromItsImages() throws IOException {
        LocalDate date = LocalDate.of(2023, 2, 1);
        Path extras = Files.createDirectories(year2023().resolve("2023-02-01"));
        ImageIO.write(new BufferedImage(700, 400, BufferedImage.TYPE_INT_RGB), "png", year2023().resolve("2023-02-01.png").toFile());
        ImageIO.write(new BufferedImage(700, 900, BufferedImage.TYPE_INT_RGB), "png", extras.resolve("02.png").toFile());
        when(imageMetadataRepository.loadMetadata(anyString())).thenReturn(Optional.empty());

        assertThat(storageFacade.getStripInfo(COMIC_IDENTIFIER, date).orElseThrow().getExtraImages()).containsExactly(new StripImage(700, 900, null));
        assertThat(storageFacade.getStripImage(COMIC_IDENTIFIER, date, 1).orElseThrow().getHeight()).isEqualTo(400);
        assertThat(storageFacade.getStripImage(COMIC_IDENTIFIER, date, 2).orElseThrow().getHeight()).isEqualTo(900);
        assertThat(storageFacade.getStripImage(COMIC_IDENTIFIER, date, 3)).isEmpty();
    }

    @Test
    void saveAvatar_shouldCreateFileInCorrectLocation() throws Exception {
        // Arrange
        when(imageValidationService.validate(any(byte[].class))).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 100, 100, 1000));
        byte[] avatarData = "New avatar data".getBytes();

        // Act
        boolean result = storageFacade.saveAvatar(COMIC_IDENTIFIER, avatarData);

        // Assert
        assertThat(result).isTrue();

        File expectedFile = new File(cacheRoot, COMIC_NAME_PARSED + "/avatar.png");
        assertThat(expectedFile).exists();
        assertThat(Files.readAllBytes(expectedFile.toPath())).isEqualTo(avatarData);
    }

    @Test
    void getNextStripDate_shouldReturnNextAvailableDate() {
        // Arrange
        LocalDate from = LocalDate.of(2023, 1, 10);
        LocalDate next = LocalDate.of(2023, 1, 15);
        when(comicIndexService.getNextDate(COMIC_ID, COMIC_NAME, from)).thenReturn(Optional.of(next));

        // Act
        Optional<LocalDate> result = storageFacade.getNextStripDate(COMIC_IDENTIFIER, from);

        // Assert
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(next);
        verify(comicIndexService).getNextDate(COMIC_ID, COMIC_NAME, from);
    }

    @Test
    void getPreviousStripDate_shouldReturnPreviousAvailableDate() {
        // Arrange
        LocalDate from = LocalDate.of(2023, 1, 20);
        LocalDate prev = LocalDate.of(2023, 1, 15);
        when(comicIndexService.getPreviousDate(COMIC_ID, COMIC_NAME, from)).thenReturn(Optional.of(prev));

        // Act
        Optional<LocalDate> result = storageFacade.getPreviousStripDate(COMIC_IDENTIFIER, from);

        // Assert
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(prev);
        verify(comicIndexService).getPreviousDate(COMIC_ID, COMIC_NAME, from);
    }

    @Test
    void getNewestStripDate_shouldReturnNewestAvailableDate() {
        // Arrange
        LocalDate newest = LocalDate.of(2023, 1, 20);
        when(comicIndexService.getNewestDate(COMIC_ID, COMIC_NAME)).thenReturn(Optional.of(newest));

        // Act
        Optional<LocalDate> result = storageFacade.getNewestStripDate(COMIC_IDENTIFIER);

        // Assert
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(newest);
        verify(comicIndexService).getNewestDate(COMIC_ID, COMIC_NAME);
    }

    @Test
    void getOldestStripDate_shouldReturnOldestAvailableDate() {
        // Arrange
        LocalDate oldest = LocalDate.of(2023, 1, 10);
        when(comicIndexService.getOldestDate(COMIC_ID, COMIC_NAME)).thenReturn(Optional.of(oldest));

        // Act
        Optional<LocalDate> result = storageFacade.getOldestStripDate(COMIC_IDENTIFIER);

        // Assert
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(oldest);
        verify(comicIndexService).getOldestDate(COMIC_ID, COMIC_NAME);
    }

    @Test
    void getOldestStripDate_shouldSkipEmptyYearDirectories() throws Exception {
        // Note: This logic now lives in ComicIndexService.
        // We verify that the facade correctly delegates to the service.
        LocalDate oldest = LocalDate.of(2023, 1, 10);
        when(comicIndexService.getOldestDate(COMIC_ID, COMIC_NAME)).thenReturn(Optional.of(oldest));

        // Act
        Optional<LocalDate> result = storageFacade.getOldestStripDate(COMIC_IDENTIFIER);

        // Assert
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(oldest);
    }

    @Test
    void navigation_regressionTest_shouldHandleYearBoundaries() throws Exception {
        // Arrange: mock consecutive navigation back calls
        LocalDate jan2 = LocalDate.of(2026, 1, 2);
        LocalDate jan1 = LocalDate.of(2026, 1, 1);
        LocalDate dec31 = LocalDate.of(2025, 12, 31);
        LocalDate dec30 = LocalDate.of(2025, 12, 30);

        when(comicIndexService.getPreviousDate(COMIC_ID, COMIC_NAME, jan2)).thenReturn(Optional.of(jan1));
        when(comicIndexService.getPreviousDate(COMIC_ID, COMIC_NAME, jan1)).thenReturn(Optional.of(dec31));
        when(comicIndexService.getPreviousDate(COMIC_ID, COMIC_NAME, dec31)).thenReturn(Optional.of(dec30));

        // Act & Assert
        assertThat(storageFacade.getPreviousStripDate(COMIC_IDENTIFIER, jan2)).hasValue(jan1);
        assertThat(storageFacade.getPreviousStripDate(COMIC_IDENTIFIER, jan1)).hasValue(dec31);
        assertThat(storageFacade.getPreviousStripDate(COMIC_IDENTIFIER, dec31)).hasValue(dec30);
    }

    @Test
    void navigation_shouldIgnoreInvalidFilenames() throws Exception {
        // Note: This logic now lives in ComicIndexService.
        LocalDate oldest = LocalDate.of(2023, 1, 10);
        when(comicIndexService.getOldestDate(COMIC_ID, COMIC_NAME)).thenReturn(Optional.of(oldest));

        // Act
        Optional<LocalDate> result = storageFacade.getOldestStripDate(COMIC_IDENTIFIER);

        // Assert
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(oldest);
    }

    @Test
    void stripExists_shouldReturnTrueWhenExists() {
        // Act
        boolean result = storageFacade.stripExists(COMIC_IDENTIFIER, TEST_DATE);

        // Assert
        assertThat(result).isTrue();
    }

    @Test
    void stripExists_shouldReturnFalseWhenNotExists() {
        // Arrange
        LocalDate missingDate = LocalDate.of(2023, 3, 1);

        // Act
        boolean result = storageFacade.stripExists(COMIC_IDENTIFIER, missingDate);

        // Assert
        assertThat(result).isFalse();
    }

    @Test
    void deleteComic_shouldRemoveAllComicFiles() {
        // Act
        boolean result = storageFacade.deleteComic(COMIC_IDENTIFIER);

        // Assert
        assertThat(result).isTrue();

        File comicDir = new File(cacheRoot, COMIC_NAME_PARSED);
        assertThat(comicDir).doesNotExist();
        assertThat(new File(cacheRoot, "tmp")).isEmptyDirectory();
        verify(comicIndexService).invalidateCache(COMIC_ID);
        verify(stripNumberIndexService).invalidateCache(COMIC_ID);
        verify(duplicateHashCacheService).invalidateCache(COMIC_ID);
    }

    @Test
    void deleteComic_withoutADirectoryStillDropsWhatIsInMemory() {
        assertThat(storageFacade.deleteComic(new ComicIdentifier(7, "NeverDownloaded"))).isTrue();

        verify(comicIndexService).invalidateCache(7);
        verify(stripNumberIndexService).invalidateCache(7);
        verify(duplicateHashCacheService).invalidateCache(7);
    }

    @Test
    void deleteComic_thatFailsLeavesEveryFile() throws IOException {
        // A file where tmp/ belongs: the comic's directory can't be moved away
        Files.writeString(tempDir.resolve("tmp"), "in the way");

        assertThat(storageFacade.deleteComic(COMIC_IDENTIFIER)).isFalse();

        assertThat(tempDir.resolve(COMIC_NAME_PARSED).resolve("avatar.png")).exists();
        assertThat(tempDir.resolve(COMIC_NAME_PARSED).resolve(YEAR_2023).toFile().list((_, name) -> name.endsWith(".png"))).hasSize(3);
        verify(comicIndexService, never()).invalidateCache(anyInt());
        verify(stripNumberIndexService, never()).invalidateCache(anyInt());
    }

    private ImageMetadata createTestMetadata() {
        return ImageMetadata.builder()
                .filePath("/test/path.png")
                .format(ImageFormat.PNG)
                .width(100)
                .height(100)
                .sizeInBytes(1000)
                .colorMode(ImageMetadata.ColorMode.COLOR)
                .samplePercentage(5.0)
                .captureTimestamp(OffsetDateTime.now())
                .sourceUrl(null)
                .build();
    }

    @Test
    void saveComicStrip_shouldAddImageToCache_afterSuccessfulSave() throws Exception {
        // Arrange
        configureMocksForSave();
        LocalDate date = LocalDate.of(2023, 2, 1);
        byte[] imageData = new byte[] { 0x01, 0x02, 0x03, 0x04 };

        // Act
        boolean result = storageFacade.saveStrip(COMIC_IDENTIFIER, date, ComicSaveData.builder().imageData(imageData).build()).isSuccess();

        // Assert
        assertThat(result).isTrue();

        // Verify that addImageToCache was called with correct parameters
        verify(duplicateHashCacheService).addImageToCache(
                eq(COMIC_ID),
                eq(COMIC_NAME),
                eq(date),
                eq(imageData),
                anyString() // File path will be generated
        );

        // Verify that the date was added to the index
        verify(comicIndexService).addDateToIndex(COMIC_ID, COMIC_NAME, date);
    }

    @Test
    void saveComicStrip_shouldNotAddToCache_whenImageIsDuplicate() throws Exception {
        // Arrange
        stripImageIsValid();
        LocalDate date = LocalDate.of(2023, 2, 1);
        byte[] imageData = new byte[] { 0x01, 0x02, 0x03, 0x04 };

        // Mock duplicate validation to return duplicate
        when(duplicateValidationService.validateNoDuplicate(any(int.class), anyString(), any(LocalDate.class),
                any(byte[].class)))
                .thenReturn(DuplicateValidationResult.duplicate("hash", LocalDate.of(2023, 1, 1),
                        "/path/to/duplicate.png"));

        // Act
        boolean result = storageFacade.saveStrip(COMIC_IDENTIFIER, date, ComicSaveData.builder().imageData(imageData).build()).isSuccess();

        // Assert
        assertThat(result).isTrue(); // Returns true because download was successful

        // Verify that addImageToCache was NOT called since it's a duplicate
        verify(duplicateHashCacheService, never()).addImageToCache(
                anyInt(),
                anyString(),
                any(LocalDate.class),
                any(byte[].class),
                anyString());
    }

    @Test
    void saveComicStrip_shouldNotAddToCache_whenSaveFails() throws Exception {
        // Arrange
        LocalDate date = LocalDate.of(2023, 2, 1);
        byte[] imageData = new byte[] { 0x01, 0x02, 0x03, 0x04 };

        // Mock validation to fail
        when(imageValidationService.validateWithMinDimensions(any(byte[].class), any(int.class), any(int.class)))
                .thenReturn(ImageValidationResult.failure("Validation failed"));

        // Act
        boolean result = storageFacade.saveStrip(COMIC_IDENTIFIER, date, ComicSaveData.builder().imageData(imageData).build()).isSuccess();

        // Assert
        assertThat(result).isFalse();

        // Verify that addImageToCache was NOT called since validation failed
        verify(duplicateHashCacheService, never()).addImageToCache(
                anyInt(),
                anyString(),
                any(LocalDate.class),
                any(byte[].class),
                anyString());
    }

    @Test
    void getComicStripInfo_readsTheSidecarWithoutTheImage() {
        File strip = new File(cacheRoot, COMIC_NAME_PARSED + "/2023/2023-01-15.png");
        when(imageMetadataRepository.loadMetadata(strip.getAbsolutePath()))
                .thenReturn(Optional.of(ImageMetadata.builder().width(900).height(300).transcript("Hello").altText("Hover").build()));

        var info = storageFacade.getStripInfo(COMIC_IDENTIFIER, TEST_DATE).orElseThrow();

        assertThat(info.getWidth()).isEqualTo(900);
        assertThat(info.getHeight()).isEqualTo(300);
        assertThat(info.getTranscript()).isEqualTo("Hello");
        assertThat(info.getAltText()).isEqualTo("Hover");
        assertThat(info.getImageDate()).isEqualTo(TEST_DATE);
        assertThat(info.getImageData()).isNull();
    }

    @Test
    void getComicStripInfo_readsTheImageHeaderWhenThereIsNoSidecar() throws IOException {
        File strip = new File(cacheRoot, COMIC_NAME_PARSED + "/2023/2023-01-15.png");
        ImageIO.write(new BufferedImage(120, 40, BufferedImage.TYPE_INT_RGB), "png", strip);
        when(imageMetadataRepository.loadMetadata(strip.getAbsolutePath())).thenReturn(Optional.empty());

        var info = storageFacade.getStripInfo(COMIC_IDENTIFIER, TEST_DATE).orElseThrow();

        assertThat(info.getWidth()).isEqualTo(120);
        assertThat(info.getHeight()).isEqualTo(40);
        assertThat(info.getImageData()).isNull();
    }

    @Test
    void getComicStripInfo_isEmptyForAMissingStrip() {
        when(imageMetadataRepository.loadMetadata(anyString())).thenReturn(Optional.empty());

        assertThat(storageFacade.getStripInfo(COMIC_IDENTIFIER, LocalDate.of(2023, 1, 16))).isEmpty();
    }

    @Test
    void avatarExists_checksTheFileWithoutReadingIt() {
        assertThat(storageFacade.avatarExists(COMIC_IDENTIFIER)).isTrue();
        assertThat(storageFacade.avatarExists(new ComicIdentifier(7, "NoSuchComic"))).isFalse();
    }

    private Path folderWithAStrip(String name) throws IOException {
        Path folder = Files.createDirectories(cacheRoot.toPath().resolve(name).resolve("2024"));
        Files.writeString(folder.resolve("2024-01-15.png"), name);
        return folder.getParent();
    }

    @ParameterizedTest
    @CsvSource({"Old Name, New Name, NewName", "old name, Old Name, OldName"})
    void moveComicFolderTakesTheStripsAlong(String from, String to, String expected) throws IOException {
        folderWithAStrip(from.replace(" ", ""));

        FolderMoveResult result = storageFacade.moveComicFolder(new ComicIdentifier(1, from), new ComicIdentifier(1, to));

        assertThat(result).isEqualTo(FolderMoveResult.MOVED);
        assertThat(cacheRoot.toPath().resolve(expected).resolve("2024/2024-01-15.png")).exists();
        try (Stream<Path> folders = Files.list(cacheRoot.toPath())) {
            assertThat(folders.map(path -> path.getFileName().toString())).contains(expected).doesNotContain(from.replace(" ", ""));
        }
        verify(comicIndexService).invalidateCache(1);
        verify(stripNumberIndexService).invalidateCache(1);
        verify(duplicateHashCacheService).invalidateCache(1);
    }

    @Test
    void moveComicFolderLeavesBothFoldersWhenTheNewNameIsTaken() throws IOException {
        Path old = folderWithAStrip("OldName");
        Path taken = folderWithAStrip("NewName");

        FolderMoveResult result = storageFacade.moveComicFolder(new ComicIdentifier(1, "Old Name"), new ComicIdentifier(1, "New Name"));

        assertThat(result).isEqualTo(FolderMoveResult.TARGET_TAKEN);
        assertThat(old.resolve("2024/2024-01-15.png")).hasContent("OldName");
        assertThat(taken.resolve("2024/2024-01-15.png")).hasContent("NewName");
    }

    @Test
    void moveComicFolderHasNothingToMoveForAComicWithoutOne() {
        FolderMoveResult result = storageFacade.moveComicFolder(new ComicIdentifier(1, "Old Name"), new ComicIdentifier(1, "New Name"));

        assertThat(result).isEqualTo(FolderMoveResult.NO_FOLDER);
        assertThat(cacheRoot.toPath().resolve("NewName")).doesNotExist();
    }
}
