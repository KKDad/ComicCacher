package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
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
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicConfig;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageMetadata;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripImage;
import org.stapledon.common.service.AnalysisService;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ValidationService;
import org.stapledon.engine.batch.config.ImageMetadataBackfillJobConfig;
import org.stapledon.engine.storage.ImageMetadataRepository;

@ExtendWith(MockitoExtension.class)
class ImageMetadataBackfillJobConfigTest {

    @Mock
    private CacheProperties cacheProperties;

    @Mock
    private ValidationService imageValidationService;

    @Mock
    private AnalysisService imageAnalysisService;

    @Mock
    private ImageMetadataRepository imageMetadataRepository;

    @Mock
    private ComicConfigurationService comicConfigurationService;

    @Mock
    private StripTextMigrationService stripTextMigrationService;

    @Mock
    private JobRepository jobRepository;

    @Mock
    private JsonBatchExecutionTracker jsonBatchExecutionTracker;

    @TempDir
    File tempDir;

    private ImageMetadataBackfillJobConfig config;

    @BeforeEach
    void setUp() {
        config = new ImageMetadataBackfillJobConfig(cacheProperties, imageValidationService, imageAnalysisService, imageMetadataRepository, comicConfigurationService,
                stripTextMigrationService);
        setField(config, "batchSize", 100);
    }

    @Test
    void imageMetadataBackfillJob_shouldBeCreated() {
        Step mockStep = mock(Step.class);

        Job job = config.imageMetadataBackfillJob(jobRepository, mockStep, mock(Step.class), jsonBatchExecutionTracker);

        assertThat(job).isNotNull();
        assertThat(job.getName()).isEqualTo("ImageMetadataBackfillJob");
    }

    @Test
    void imageBackfillTasklet_withNullParam_usesPropertyDefault() throws Exception {
        when(cacheProperties.getLocation()).thenReturn(tempDir.getAbsolutePath());
        when(comicConfigurationService.loadComicConfig()).thenReturn(configWith());

        Tasklet tasklet = config.imageBackfillTasklet(null);
        RepeatStatus status = tasklet.execute(null, null);

        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
    }

    @Test
    void imageBackfillTasklet_withParam_usesOverride() throws Exception {
        when(cacheProperties.getLocation()).thenReturn(tempDir.getAbsolutePath());
        when(comicConfigurationService.loadComicConfig()).thenReturn(configWith());

        Tasklet tasklet = config.imageBackfillTasklet("50");
        RepeatStatus status = tasklet.execute(null, null);

        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
    }

    @Test
    void imageBackfillTasklet_withNonExistentCacheDir_finishesGracefully() throws Exception {
        when(cacheProperties.getLocation()).thenReturn("/nonexistent/path");

        Tasklet tasklet = config.imageBackfillTasklet(null);
        RepeatStatus status = tasklet.execute(null, null);

        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
    }

    private static ComicConfig configWith(Comic... comics) {
        ComicConfig config = new ComicConfig();
        config.setItems(new ConcurrentHashMap<>());
        for (Comic comic : comics) {
            config.getItems().put(comic.getId(), comic);
        }
        return config;
    }

    private void image(String path) throws Exception {
        Path file = tempDir.toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[] {1});
    }

    private void givenImagesAreAnalysed() throws Exception {
        when(cacheProperties.getLocation()).thenReturn(tempDir.getAbsolutePath());
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 100, 100, 1));
        when(imageAnalysisService.analyzeImage(anyInt(), any(), any(byte[].class), any(), any(), any()))
                .thenAnswer(inv -> ImageMetadata.builder().comicId(inv.getArgument(0)).comicName(inv.getArgument(1)).filePath(inv.getArgument(3)).build());
        when(imageMetadataRepository.saveMetadata(any())).thenReturn(true);
    }

    @Test
    void onlyStripsOfConfiguredComicsGetASidecar() throws Exception {
        givenImagesAreAnalysed();
        when(comicConfigurationService.loadComicConfig()).thenReturn(configWith(Comic.builder().id(5).name("Known Comic").build()));
        image("KnownComic/2024/2024-01-15.png");
        image("KnownComic/avatar.png");
        image("KnownComic/@eaDir/2024/thumb.png");
        image("KnownComic/2024/@eaDir/2024-01-15.png/SYNOPHOTO_THUMB_M.jpg");
        image("Unknown/2024/2024-01-15.png");
        image("tmp/catalog-thumbnails/gocomics/garfield.png");
        image("metrics-history/chart.png");
        image("batch-logs/chart.png");
        image("@eaDir/thumb.png");
        image("stray.png");

        config.imageBackfillTasklet(null).execute(null, null);

        ArgumentCaptor<ImageMetadata> saved = ArgumentCaptor.forClass(ImageMetadata.class);
        verify(imageMetadataRepository).saveMetadata(saved.capture());
        assertThat(saved.getValue().getComicId()).isEqualTo(5);
        assertThat(saved.getValue().getComicName()).isEqualTo("Known Comic");
        assertThat(Path.of(saved.getValue().getFilePath())).isEqualTo(tempDir.toPath().toAbsolutePath().resolve("KnownComic/2024/2024-01-15.png"));
    }

    @Test
    void aStripsImagesAfterItsFirstGoIntoItsSidecar() throws Exception {
        givenImagesAreAnalysed();
        when(comicConfigurationService.loadComicConfig()).thenReturn(configWith(Comic.builder().id(5).name("Oatmeal").build()));
        image("Oatmeal/2024/2024-01-15.png");
        Path extra = Files.createDirectories(tempDir.toPath().resolve("Oatmeal/2024/2024-01-15")).resolve("02.png");
        ImageIO.write(new BufferedImage(70, 30, BufferedImage.TYPE_INT_RGB), "png", extra.toFile());

        config.imageBackfillTasklet(null).execute(null, null);

        ArgumentCaptor<ImageMetadata> saved = ArgumentCaptor.forClass(ImageMetadata.class);
        verify(imageMetadataRepository).saveMetadata(saved.capture());
        assertThat(saved.getValue().getExtraImages()).containsExactly(new StripImage(70, 30, null));
    }

    @Test
    void aComicAddedAfterTheFirstRunGetsItsOwnId() throws Exception {
        givenImagesAreAnalysed();
        Comic first = Comic.builder().id(1).name("First").build();
        when(comicConfigurationService.loadComicConfig())
                .thenReturn(configWith(first))
                .thenReturn(configWith(first, Comic.builder().id(2).name("Second").build()));
        image("First/2024/2024-01-15.png");
        config.imageBackfillTasklet(null).execute(null, null);
        image("Second/2024/2024-01-16.png");
        when(imageMetadataRepository.metadataExists(any())).thenAnswer(inv -> inv.<String>getArgument(0).contains("First"));

        config.imageBackfillTasklet(null).execute(null, null);

        ArgumentCaptor<ImageMetadata> saved = ArgumentCaptor.forClass(ImageMetadata.class);
        verify(imageMetadataRepository, times(2)).saveMetadata(saved.capture());
        assertThat(saved.getAllValues()).extracting(ImageMetadata::getComicId).containsExactly(1, 2);
    }

    @Test
    void aRunStopsAtItsLimit() throws Exception {
        givenImagesAreAnalysed();
        when(comicConfigurationService.loadComicConfig()).thenReturn(configWith(Comic.builder().id(1).name("First").build(), Comic.builder().id(2).name("Second").build()));
        for (int i = 0; i < 60; i++) {
            image("First/2024/" + i + ".png");
            image("Second/2024/" + i + ".png");
        }

        // Batches of 1, a hundred batches per run
        config.imageBackfillTasklet("1").execute(null, null);

        verify(imageMetadataRepository, times(100)).saveMetadata(any());
    }

    private void setField(Object target, String fieldName, Object value) {
        try {
            var field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(target, value);
        } catch (Exception e) {
            throw new RuntimeException("Failed to set field: " + fieldName, e);
        }
    }
}
