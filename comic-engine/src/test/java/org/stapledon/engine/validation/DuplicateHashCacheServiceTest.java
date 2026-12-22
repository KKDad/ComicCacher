package org.stapledon.engine.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.HashAlgorithm;
import org.stapledon.common.dto.ImageHashRecord;
import org.stapledon.common.service.ImageHasher;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.storage.DuplicateImageHashRepository;

/**
 * Unit tests for DuplicateHashCacheService.
 * Tests cache management, backfill, and algorithm change detection.
 */
@ExtendWith(MockitoExtension.class)
class DuplicateHashCacheServiceTest {

    @TempDir
    Path tempDir;

    @Mock
    private DuplicateImageHashRepository hashRepository;

    @Mock
    private ImageHasherFactory imageHasherFactory;

    @Mock
    private ImageHasher imageHasher;

    @Mock
    private CacheProperties cacheProperties;

    private DuplicateHashCacheService service;

    private static final int COMIC_ID = 42;
    private static final String COMIC_NAME = "TestComic";
    private static final int YEAR = 2023;
    private static final String TEST_HASH = "abc123def456";
    private static final HashAlgorithm CURRENT_ALGORITHM = HashAlgorithm.DIFFERENCE_HASH;

    @BeforeEach
    void setUp() {
        service = new DuplicateHashCacheService(hashRepository, imageHasherFactory, cacheProperties);
    }

    @Test
    void loadHashesWithBackfillEmptyCacheNoExistingImagesReturnsEmptyMap() {
        // Given
        Map<String, ImageHashRecord> emptyMap = new ConcurrentHashMap<>();
        when(hashRepository.loadHashes(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(emptyMap);

        Path yearDir = tempDir.resolve(COMIC_NAME).resolve(String.valueOf(YEAR));
        when(hashRepository.getYearDirectory(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(yearDir);

        // When
        Map<String, ImageHashRecord> result = service.loadHashesWithBackfill(COMIC_ID, COMIC_NAME, YEAR);

        // Then
        assertThat(result).as("Result should not be null").isNotNull();
        assertThat(result.isEmpty()).as("Result should be empty when no images exist").isTrue();
        verify(hashRepository, never()).replaceHashes(anyInt(), anyString(), anyInt(), any(), anyBoolean());
    }

    @Test
    void loadHashesWithBackfillEmptyCacheWithExistingImagesBackfillsCache() throws Exception {
        // Given
        when(cacheProperties.getHashAlgorithm()).thenReturn(CURRENT_ALGORITHM);
        when(imageHasherFactory.getImageHasher()).thenReturn(imageHasher);

        Map<String, ImageHashRecord> emptyMap = new ConcurrentHashMap<>();
        when(hashRepository.loadHashes(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(emptyMap);

        // Create test directory with images
        Path yearDir = tempDir.resolve(COMIC_NAME).resolve(String.valueOf(YEAR));
        Files.createDirectories(yearDir);
        Path image1 = yearDir.resolve("2023-01-15.png");
        Path image2 = yearDir.resolve("2023-01-16.png");
        Files.write(image1, "test image 1".getBytes());
        Files.write(image2, "test image 2".getBytes());

        when(hashRepository.getYearDirectory(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(yearDir);
        when(imageHasher.calculateHash(any(byte[].class))).thenReturn("hash1", "hash2");

        // When
        Map<String, ImageHashRecord> result = service.loadHashesWithBackfill(COMIC_ID, COMIC_NAME, YEAR);

        // Then
        assertThat(result).as("Result should not be null").isNotNull();
        assertThat(result.size()).as("Should have backfilled 2 images").isEqualTo(2);
        verify(hashRepository).replaceHashes(eq(COMIC_ID), eq(COMIC_NAME), eq(YEAR), any(), eq(true));
        verify(imageHasher, times(2)).calculateHash(any(byte[].class));
    }

    @Test
    void loadHashesWithBackfillAlgorithmChangedRebuildsCache() throws Exception {
        // Given
        when(cacheProperties.getHashAlgorithm()).thenReturn(CURRENT_ALGORITHM);
        when(imageHasherFactory.getImageHasher()).thenReturn(imageHasher);

        Map<String, ImageHashRecord> existingMap = new ConcurrentHashMap<>();
        ImageHashRecord oldRecord = ImageHashRecord.builder()
                .hash("old-hash")
                .date(LocalDate.of(2023, 1, 15))
                .filePath("/path/to/image.png")
                .algorithm(HashAlgorithm.MD5) // Different algorithm
                .build();
        existingMap.put("old-hash", oldRecord);

        when(hashRepository.loadHashes(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(existingMap);

        // Create test directory with images
        Path yearDir = tempDir.resolve(COMIC_NAME).resolve(String.valueOf(YEAR));
        Files.createDirectories(yearDir);
        Path image1 = yearDir.resolve("2023-01-15.png");
        Files.write(image1, "test image 1".getBytes());

        when(hashRepository.getYearDirectory(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(yearDir);
        when(imageHasher.calculateHash(any(byte[].class))).thenReturn("new-hash");

        // When
        Map<String, ImageHashRecord> result = service.loadHashesWithBackfill(COMIC_ID, COMIC_NAME, YEAR);

        // Then
        assertThat(result).as("Result should not be null").isNotNull();
        assertThat(result.containsKey("new-hash")).as("Should have new hash with current algorithm").isTrue();
        verify(hashRepository).replaceHashes(eq(COMIC_ID), eq(COMIC_NAME), eq(YEAR), any(), eq(true));
        verify(imageHasher).calculateHash(any(byte[].class));
    }

    @Test
    void loadHashesWithBackfillSameAlgorithmDoesNotRebuild() {
        // Given
        when(cacheProperties.getHashAlgorithm()).thenReturn(CURRENT_ALGORITHM);

        Map<String, ImageHashRecord> existingMap = new ConcurrentHashMap<>();
        ImageHashRecord existingRecord = ImageHashRecord.builder()
                .hash(TEST_HASH)
                .date(LocalDate.of(2023, 1, 15))
                .filePath("/path/to/image.png")
                .algorithm(CURRENT_ALGORITHM) // Same algorithm
                .build();
        existingMap.put(TEST_HASH, existingRecord);

        when(hashRepository.loadHashes(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(existingMap);

        // When
        Map<String, ImageHashRecord> result = service.loadHashesWithBackfill(COMIC_ID, COMIC_NAME, YEAR);

        // Then
        assertThat(result).as("Result should not be null").isNotNull();
        assertThat(result.size()).as("Should return existing cache").isEqualTo(1);
        assertThat(result.containsKey(TEST_HASH)).as("Should contain existing hash").isTrue();
        verify(hashRepository, never()).replaceHashes(anyInt(), anyString(), anyInt(), any(), anyBoolean());
    }

    @Test
    void findByHashLoadsWithBackfillAndFinds() {
        // Given
        when(cacheProperties.getHashAlgorithm()).thenReturn(CURRENT_ALGORITHM);

        Map<String, ImageHashRecord> existingMap = new ConcurrentHashMap<>();
        ImageHashRecord record = ImageHashRecord.builder()
                .hash(TEST_HASH)
                .date(LocalDate.of(2023, 1, 15))
                .filePath("/path/to/image.png")
                .algorithm(CURRENT_ALGORITHM)
                .build();
        existingMap.put(TEST_HASH, record);

        when(hashRepository.loadHashes(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(existingMap);
        when(hashRepository.findByHash(COMIC_ID, COMIC_NAME, YEAR, TEST_HASH)).thenReturn(Optional.of(record));

        // When
        Optional<ImageHashRecord> result = service.findByHash(COMIC_ID, COMIC_NAME, YEAR, TEST_HASH);

        // Then
        assertThat(result.isPresent()).as("Should find the hash").isTrue();
        assertThat(result.get().getHash()).as("Hash should match").isEqualTo(TEST_HASH);
        verify(hashRepository).findByHash(COMIC_ID, COMIC_NAME, YEAR, TEST_HASH);
    }

    @Test
    void findByHashNotFoundReturnsEmpty() {
        // Given
        Map<String, ImageHashRecord> emptyMap = new ConcurrentHashMap<>();
        when(hashRepository.loadHashes(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(emptyMap);

        Path yearDir = tempDir.resolve(COMIC_NAME).resolve(String.valueOf(YEAR));
        when(hashRepository.getYearDirectory(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(yearDir);
        when(hashRepository.findByHash(COMIC_ID, COMIC_NAME, YEAR, "nonexistent")).thenReturn(Optional.empty());

        // When
        Optional<ImageHashRecord> result = service.findByHash(COMIC_ID, COMIC_NAME, YEAR, "nonexistent");

        // Then
        assertThat(result.isPresent()).as("Should not find non-existent hash").isFalse();
    }

    @Test
    void addImageToCacheSuccessfulHashAddsToRepository() {
        // Given
        when(cacheProperties.getHashAlgorithm()).thenReturn(CURRENT_ALGORITHM);
        when(imageHasherFactory.getImageHasher()).thenReturn(imageHasher);

        LocalDate date = LocalDate.of(2023, 1, 15);
        byte[] imageData = "test image data".getBytes();
        String filePath = "/path/to/image.png";

        when(imageHasher.calculateHash(imageData)).thenReturn(TEST_HASH);

        // When
        service.addImageToCache(COMIC_ID, COMIC_NAME, date, imageData, filePath);

        // Then
        ArgumentCaptor<ImageHashRecord> recordCaptor = ArgumentCaptor.forClass(ImageHashRecord.class);
        verify(hashRepository).addHash(eq(COMIC_ID), eq(COMIC_NAME), eq(YEAR), recordCaptor.capture());

        ImageHashRecord capturedRecord = recordCaptor.getValue();
        assertThat(capturedRecord.getHash()).as("Hash should match").isEqualTo(TEST_HASH);
        assertThat(capturedRecord.getDate()).as("Date should match").isEqualTo(date);
        assertThat(capturedRecord.getFilePath()).as("File path should match").isEqualTo(filePath);
        assertThat(capturedRecord.getAlgorithm()).as("Algorithm should match").isEqualTo(CURRENT_ALGORITHM);
    }

    @Test
    void addImageToCacheHashCalculationFailsDoesNotAddToRepository() {
        // Given
        when(imageHasherFactory.getImageHasher()).thenReturn(imageHasher);

        LocalDate date = LocalDate.of(2023, 1, 15);
        byte[] imageData = "test image data".getBytes();
        String filePath = "/path/to/image.png";

        when(imageHasher.calculateHash(imageData)).thenReturn(null);

        // When
        service.addImageToCache(COMIC_ID, COMIC_NAME, date, imageData, filePath);

        // Then
        verify(hashRepository, never()).addHash(anyInt(), anyString(), anyInt(), any());
    }

    @Test
    void addImageToCacheUsesCorrectYear() {
        // Given
        when(cacheProperties.getHashAlgorithm()).thenReturn(CURRENT_ALGORITHM);
        when(imageHasherFactory.getImageHasher()).thenReturn(imageHasher);

        LocalDate date = LocalDate.of(2025, 12, 31);
        byte[] imageData = "test image data".getBytes();
        String filePath = "/path/to/image.png";

        when(imageHasher.calculateHash(imageData)).thenReturn(TEST_HASH);

        // When
        service.addImageToCache(COMIC_ID, COMIC_NAME, date, imageData, filePath);

        // Then
        verify(hashRepository).addHash(eq(COMIC_ID), eq(COMIC_NAME), eq(2025), any());
    }

    @Test
    void backfillExistingImagesIgnoresNonPngFiles() throws Exception {
        // Given
        when(cacheProperties.getHashAlgorithm()).thenReturn(CURRENT_ALGORITHM);
        when(imageHasherFactory.getImageHasher()).thenReturn(imageHasher);

        Map<String, ImageHashRecord> emptyMap = new ConcurrentHashMap<>();
        when(hashRepository.loadHashes(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(emptyMap);

        // Create test directory with mixed files
        Path yearDir = tempDir.resolve(COMIC_NAME).resolve(String.valueOf(YEAR));
        Files.createDirectories(yearDir);
        Path pngFile = yearDir.resolve("2023-01-15.png");
        Path jpgFile = yearDir.resolve("2023-01-16.jpg");
        Path txtFile = yearDir.resolve("readme.txt");
        Files.write(pngFile, "test image".getBytes());
        Files.write(jpgFile, "test jpeg".getBytes());
        Files.write(txtFile, "test text".getBytes());

        when(hashRepository.getYearDirectory(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(yearDir);
        when(imageHasher.calculateHash(any(byte[].class))).thenReturn("hash1");

        // When
        Map<String, ImageHashRecord> result = service.loadHashesWithBackfill(COMIC_ID, COMIC_NAME, YEAR);

        // Then
        assertThat(result.size()).as("Should only backfill PNG files").isEqualTo(1);
        verify(imageHasher, times(1)).calculateHash(any(byte[].class));
    }

    @Test
    void backfillExistingImagesHandlesInvalidFilenames() throws Exception {
        // Given
        Map<String, ImageHashRecord> emptyMap = new ConcurrentHashMap<>();
        when(hashRepository.loadHashes(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(emptyMap);

        // Create test directory with invalid filename
        Path yearDir = tempDir.resolve(COMIC_NAME).resolve(String.valueOf(YEAR));
        Files.createDirectories(yearDir);
        Path invalidFile = yearDir.resolve("invalid-date.png");
        Files.write(invalidFile, "test image".getBytes());

        when(hashRepository.getYearDirectory(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(yearDir);

        // When
        Map<String, ImageHashRecord> result = service.loadHashesWithBackfill(COMIC_ID, COMIC_NAME, YEAR);

        // Then
        assertThat(result.isEmpty()).as("Should not backfill files with invalid date format").isTrue();
        verify(imageHasher, never()).calculateHash(any(byte[].class));
    }

    @Test
    void loadHashesWithBackfillNullAlgorithmInExistingRecordDoesNotCrash() {
        // Given
        Map<String, ImageHashRecord> existingMap = new ConcurrentHashMap<>();
        ImageHashRecord recordWithNullAlgorithm = ImageHashRecord.builder()
                .hash(TEST_HASH)
                .date(LocalDate.of(2023, 1, 15))
                .filePath("/path/to/image.png")
                .algorithm(null) // Null algorithm
                .build();
        existingMap.put(TEST_HASH, recordWithNullAlgorithm);

        when(hashRepository.loadHashes(COMIC_ID, COMIC_NAME, YEAR)).thenReturn(existingMap);

        // When
        Map<String, ImageHashRecord> result = service.loadHashesWithBackfill(COMIC_ID, COMIC_NAME, YEAR);

        // Then
        assertThat(result).as("Should handle null algorithm gracefully").isNotNull();
        assertThat(result.size()).as("Should still return the existing cache").isEqualTo(1);
    }

    @Test
    void anUnreadableImageIsHashedOnceItCanBeRead() throws Exception {
        DuplicateImageHashRepository files = new DuplicateImageHashRepository(GsonUtils.createGson(), CacheProperties.builder().location(tempDir.toString()).build());
        service = new DuplicateHashCacheService(files, imageHasherFactory, cacheProperties);
        when(cacheProperties.getHashAlgorithm()).thenReturn(CURRENT_ALGORITHM);
        when(imageHasherFactory.getImageHasher()).thenReturn(imageHasher);
        when(imageHasher.calculateHash(any(byte[].class))).thenAnswer(inv -> "hash of " + new String(inv.<byte[]>getArgument(0)));
        Path yearDir = Files.createDirectories(files.getYearDirectory(COMIC_ID, COMIC_NAME, YEAR));
        Files.writeString(yearDir.resolve("2023-01-15.png"), "one");
        // Reading a directory fails with an IOException, like a file on storage that isn't answering
        Path unreadable = Files.createDirectory(yearDir.resolve("2023-01-16.png"));

        assertThat(service.loadHashesWithBackfill(COMIC_ID, COMIC_NAME, YEAR)).containsOnlyKeys("hash of one");
        // A new strip must not save the list while it is missing one
        service.addImageToCache(COMIC_ID, COMIC_NAME, LocalDate.of(2023, 1, 17), "three".getBytes(), "2023-01-17.png");
        assertThat(yearDir.resolve("image-hashes.json")).doesNotExist();

        Files.delete(unreadable);
        Files.writeString(unreadable, "two");

        assertThat(service.findByHash(COMIC_ID, COMIC_NAME, YEAR, "hash of two")).isPresent();
        assertThat(yearDir.resolve("image-hashes.json")).content().contains("hash of one", "hash of two");
    }
}
