package org.stapledon.engine.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.google.gson.Gson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicDateIndex;
import org.stapledon.common.util.GsonUtils;

@ExtendWith(MockitoExtension.class)
class ComicIndexServiceTest {

    @TempDir
    Path tempDir;

    private ComicIndexService indexService;
    private final Gson gson = GsonUtils.createGson();

    @Mock
    private CacheProperties cacheProperties;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(cacheProperties.getLocation()).thenReturn(tempDir.toString());
        indexService = new ComicIndexService(gson, cacheProperties, Clock.systemDefaultZone());
    }

    @Test
    void getNextDate_shouldReturnNextDate() {
        // Arrange
        int comicId = 1;
        String comicName = "TestComic";
        LocalDate d1 = LocalDate.of(2023, 1, 1);
        LocalDate d2 = LocalDate.of(2023, 1, 5);
        LocalDate d3 = LocalDate.of(2023, 1, 10);

        setupIndex(comicId, comicName, Arrays.asList(d1, d2, d3));

        // Act
        Optional<LocalDate> next = indexService.getNextDate(comicId, comicName, d1);

        // Assert
        assertThat(next).hasValue(d2);
    }

    @Test
    void getNextDate_shouldHandleMissingDate() {
        // Arrange
        int comicId = 1;
        String comicName = "TestComic";
        LocalDate d1 = LocalDate.of(2023, 1, 1);
        LocalDate d3 = LocalDate.of(2023, 1, 10);

        setupIndex(comicId, comicName, Arrays.asList(d1, d3));

        // Act
        Optional<LocalDate> next = indexService.getNextDate(comicId, comicName, LocalDate.of(2023, 1, 5));

        // Assert
        assertThat(next).hasValue(d3);
    }

    @Test
    void getPreviousDate_shouldReturnPreviousDate() {
        // Arrange
        int comicId = 1;
        String comicName = "TestComic";
        LocalDate d1 = LocalDate.of(2023, 1, 1);
        LocalDate d2 = LocalDate.of(2023, 1, 5);
        LocalDate d3 = LocalDate.of(2023, 1, 10);

        setupIndex(comicId, comicName, Arrays.asList(d1, d2, d3));

        // Act
        Optional<LocalDate> prev = indexService.getPreviousDate(comicId, comicName, d3);

        // Assert
        assertThat(prev).hasValue(d2);
    }

    @Test
    void addDateToIndex_shouldUpdateAndSave() {
        // Arrange
        int comicId = 1;
        String comicName = "TestComic";
        LocalDate d1 = LocalDate.of(2023, 1, 1);
        LocalDate d2 = LocalDate.of(2023, 1, 10);

        setupIndex(comicId, comicName, List.of(d1));

        // Act
        indexService.addDateToIndex(comicId, comicName, d2);

        // Assert
        Optional<LocalDate> next = indexService.getNextDate(comicId, comicName, d1);
        assertThat(next).hasValue(d2);

        // Check file exists
        File indexFile = new File(tempDir.toFile(), "TestComic/available-dates.json");
        assertThat(indexFile).exists();
    }

    private void setupIndex(int comicId, String comicName, List<LocalDate> dates) {
        ComicDateIndex index = ComicDateIndex.builder()
                .comicId(comicId)
                .comicName(comicName)
                .availableDates(dates)
                .lastUpdated(LocalDate.now())
                .build();

        File comicDir = new File(tempDir.toFile(), comicName);
        comicDir.mkdirs();
        File indexFile = new File(comicDir, "available-dates.json");

        try (FileWriter writer = new FileWriter(indexFile)) {
            gson.toJson(index, writer);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void addDateToIndex_shouldHandleConcurrentWrites() throws Exception {
        // Arrange
        int comicId = 1;
        String comicName = "TestComic";
        LocalDate baseDate = LocalDate.of(2023, 1, 1);

        setupIndex(comicId, comicName, List.of(baseDate));

        // Act - add 50 dates concurrently
        int numThreads = 10;
        int datesPerThread = 5;
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(numThreads);
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(numThreads);

        for (int t = 0; t < numThreads; t++) {
            final int threadNum = t;
            executor.submit(() -> {
                try {
                    for (int d = 0; d < datesPerThread; d++) {
                        LocalDate date = baseDate.plusDays(threadNum * datesPerThread + d + 1);
                        indexService.addDateToIndex(comicId, comicName, date);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await(10, java.util.concurrent.TimeUnit.SECONDS);
        executor.shutdown();

        // Assert - all dates should be present (1 original + 50 added)
        Optional<LocalDate> oldest = indexService.getOldestDate(comicId, comicName);
        Optional<LocalDate> newest = indexService.getNewestDate(comicId, comicName);

        assertThat(oldest).hasValue(baseDate);
        assertThat(newest).hasValue(baseDate.plusDays(numThreads * datesPerThread));
    }

    @Test
    void getNextDate_shouldHandleEmptyComicName() {
        // Arrange
        int comicId = 99;
        String comicName = ""; // Empty name
        LocalDate d1 = LocalDate.of(2023, 1, 1);
        LocalDate d2 = LocalDate.of(2023, 1, 5);

        // Create directory with fallback name
        File comicDir = new File(tempDir.toFile(), "comic_99");
        comicDir.mkdirs();
        ComicDateIndex index = ComicDateIndex.builder()
                .comicId(comicId)
                .comicName(comicName)
                .availableDates(Arrays.asList(d1, d2))
                .lastUpdated(LocalDate.now())
                .build();
        File indexFile = new File(comicDir, "available-dates.json");
        try (FileWriter writer = new FileWriter(indexFile)) {
            gson.toJson(index, writer);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        // Act
        Optional<LocalDate> next = indexService.getNextDate(comicId, comicName, d1);

        // Assert
        assertThat(next).hasValue(d2);
    }

    @Test
    void getNextDate_shouldReturnEmptyForNonExistentComic() {
        // Arrange - no setup, comic doesn't exist
        int comicId = 999;
        String comicName = "NonExistent";

        // Act
        Optional<LocalDate> result = indexService.getNextDate(comicId, comicName, LocalDate.now());

        // Assert - should return empty, not throw
        assertThat(result).isEmpty();
    }

    @Test
    void invalidateCache_shouldClearCachedIndex() {
        // Arrange
        int comicId = 1;
        String comicName = "TestComic";
        LocalDate d1 = LocalDate.of(2023, 1, 1);

        setupIndex(comicId, comicName, List.of(d1));

        // Load it into cache
        indexService.getNextDate(comicId, comicName, d1.minusDays(1));

        // Act - invalidate cache
        indexService.invalidateCache(comicId);

        // Now delete the file
        File indexFile = new File(tempDir.toFile(), comicName + "/available-dates.json");
        indexFile.delete();

        // Assert - should rebuild from empty directory
        Optional<LocalDate> result = indexService.getNextDate(comicId, comicName, d1.minusDays(1));
        assertThat(result).isEmpty();
    }

    private static final LocalDate D1 = LocalDate.of(2023, 1, 1);
    private static final LocalDate D2 = LocalDate.of(2023, 1, 2);

    static Stream<Arguments> indexChanges() {
        return Stream.of(
                Arguments.of("add", (Consumer<ComicIndexService>) service -> service.addDateToIndex(1, "TestComic", D2)),
                Arguments.of("remove", (Consumer<ComicIndexService>) service -> service.removeDateFromIndex(1, "TestComic", D1)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("indexChanges")
    void aChangeThatIsNotSavedIsNotKeptInMemory(String name, Consumer<ComicIndexService> change) throws IOException {
        setupIndex(1, "TestComic", List.of(D1));
        assertThat(indexService.getAvailableDates(1, "TestComic")).containsExactly(D1);
        Path comicDir = tempDir.resolve("TestComic");

        permissions(comicDir, "r-x------");
        assertThatThrownBy(() -> change.accept(indexService)).isInstanceOf(RuntimeException.class);
        permissions(comicDir, "rwx------");

        assertThat(indexService.getAvailableDates(1, "TestComic")).containsExactly(D1);
    }

    @Test
    void aStripNumberThatIsNotSavedIsNotKeptInMemory() throws IOException {
        indexService.addStripNumberToIndex(1, "TestComic", 1);
        Path comicDir = tempDir.resolve("TestComic");

        permissions(comicDir, "r-x------");
        assertThatThrownBy(() -> indexService.addStripNumberToIndex(1, "TestComic", 2)).isInstanceOf(RuntimeException.class);
        permissions(comicDir, "rwx------");

        assertThat(indexService.getDownloadedStripNumbers(1, "TestComic")).containsExactly(1);
    }

    @Test
    void aCorruptIndexIsMovedAsideAndRebuiltFromTheImages() throws IOException {
        Path year = images(D1, D2);
        Path index = Files.writeString(tempDir.resolve("TestComic/available-dates.json"), "{not json");
        // What a corrupt hash file leaves next to the strips
        Files.writeString(year.resolve("image-hashes.json.corrupt-20261222T101530Z"), "{");

        assertThat(indexService.getAvailableDates(1, "TestComic")).containsExactly(D1, D2);

        assertThat(gson.fromJson(Files.readString(index), ComicDateIndex.class).getAvailableDates()).containsExactly(D1, D2);
        try (Stream<Path> files = Files.list(tempDir.resolve("TestComic"))) {
            assertThat(files.filter(file -> file.getFileName().toString().startsWith("available-dates.json.corrupt-"))).hasSize(1);
        }
    }

    @Test
    void anUnreadableIndexIsReplacedByAScanOfTheImages() throws IOException {
        images(D1, D2);
        setupIndex(1, "TestComic", List.of(D1, D2));
        Path index = tempDir.resolve("TestComic/available-dates.json");
        permissions(index, "---------");

        indexService.addDateToIndex(1, "TestComic", LocalDate.of(2023, 1, 3));

        assertThat(gson.fromJson(Files.readString(index), ComicDateIndex.class).getAvailableDates()).containsExactly(D1, D2, LocalDate.of(2023, 1, 3));
    }

    @Test
    void aPartialScanNeverReplacesTheIndex() throws IOException {
        Path year = images(D1);
        Files.createFile(Files.createDirectory(tempDir.resolve("TestComic/2024")).resolve("2024-01-01.png"));
        setupIndex(1, "TestComic", List.of(D1, LocalDate.of(2024, 1, 1)));
        Path index = tempDir.resolve("TestComic/available-dates.json");
        String before = Files.readString(index);

        permissions(index, "---------");
        permissions(year, "---------");
        assertThat(indexService.getAvailableDates(1, "TestComic")).isEmpty();
        assertThatThrownBy(() -> indexService.addDateToIndex(1, "TestComic", LocalDate.of(2024, 1, 2))).isInstanceOf(RuntimeException.class);

        permissions(year, "rwx------");
        permissions(index, "rw-------");
        assertThat(Files.readString(index)).isEqualTo(before);
        assertThat(indexService.getAvailableDates(1, "TestComic")).containsExactly(D1, LocalDate.of(2024, 1, 1));
    }

    @Test
    void stripNumbersAddedWhileTheIndexCannotBeReadAreAddedToItLater() throws IOException {
        Path index = Files.writeString(Files.createDirectory(tempDir.resolve("TestComic")).resolve("downloaded-strips.json"), "[1, 2]");

        permissions(index, "---------");
        indexService.addStripNumberToIndex(1, "TestComic", 3);
        assertThat(indexService.getDownloadedStripNumbers(1, "TestComic")).containsExactly(3);

        permissions(index, "rw-------");
        assertThat(Files.readString(index)).isEqualTo("[1, 2]");
        assertThat(indexService.getDownloadedStripNumbers(1, "TestComic")).containsExactlyInAnyOrder(1, 2, 3);
        indexService.addStripNumberToIndex(1, "TestComic", 4);
        assertThat(gson.fromJson(Files.readString(index), int[].class)).containsExactly(1, 2, 3, 4);
    }

    @Test
    void aCorruptStripIndexIsKeptAside() throws IOException {
        Path comicDir = Files.createDirectory(tempDir.resolve("TestComic"));
        Files.writeString(comicDir.resolve("downloaded-strips.json"), "[1, 2");

        indexService.addStripNumberToIndex(1, "TestComic", 3);

        try (Stream<Path> files = Files.list(comicDir)) {
            assertThat(files.filter(file -> file.getFileName().toString().startsWith("downloaded-strips.json.corrupt-"))).singleElement()
                    .satisfies(aside -> assertThat(Files.readString(aside)).isEqualTo("[1, 2"));
        }
    }

    private Path images(LocalDate... dates) throws IOException {
        Path year = Files.createDirectories(tempDir.resolve("TestComic/2023"));
        for (LocalDate date : dates) {
            Files.createFile(year.resolve(date + ".png"));
        }
        return year;
    }

    private static void permissions(Path path, String permissions) throws IOException {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions));
    }
}
