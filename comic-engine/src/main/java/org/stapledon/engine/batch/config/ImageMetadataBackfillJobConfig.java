package org.stapledon.engine.batch.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheLayout;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ImageMetadata;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripImage;
import org.stapledon.common.service.AnalysisService;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ValidationService;
import org.stapledon.engine.batch.BatchExecutionHistory;
import org.stapledon.engine.batch.JsonBatchExecutionTracker;
import org.stapledon.engine.batch.StripTextMigrationService;
import org.stapledon.engine.batch.scheduler.CronJobScheduler;
import org.stapledon.engine.batch.scheduler.JobParameterDefinition;
import org.stapledon.engine.storage.ExtraStripImages;
import org.stapledon.engine.storage.ImageMetadataRepository;

/**
 * Spring Batch configuration for image metadata backfill job. Backfills metadata for existing images that don't have metadata files, then
 * moves xkcd's alt text out of the transcript in sidecars written before strips had alt text ({@link StripTextMigrationService}).
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "batch.image-backfill.enabled", havingValue = "true", matchIfMissing = true)
public class ImageMetadataBackfillJobConfig {

    private static final List<String> IMAGE_EXTENSIONS = List.of(".png", ".jpg", ".jpeg", ".gif", ".tif", ".tiff", ".bmp", ".webp");

    private final CacheProperties cacheProperties;
    private final ValidationService imageValidationService;
    private final AnalysisService imageAnalysisService;
    private final ImageMetadataRepository imageMetadataRepository;
    private final ComicConfigurationService comicConfigurationService;
    private final StripTextMigrationService stripTextMigrationService;

    @Value("${batch.image-backfill.batch-size:100}")
    private int batchSize;

    @Value("${batch.image-backfill.cron}")
    private String cronExpression;

    @Value("${batch.timezone}")
    private String timezone;

    private static final List<JobParameterDefinition> IMAGE_BACKFILL_PARAMETERS = List.of(
            new JobParameterDefinition("batchSize", "Batch Size", "INTEGER", false, "100", null)
    );

    /**
     * Scheduler for ImageMetadataBackfillJob - runs daily at configured cron time. Triggered by SchedulerTriggers component.
     */
    @Bean
    public CronJobScheduler imageMetadataBackfillJobScheduler(@Qualifier("imageMetadataBackfillJob") Job imageMetadataBackfillJob, JobOperator jobOperator,
            BatchExecutionHistory history) {
        return new CronJobScheduler(imageMetadataBackfillJob, cronExpression, timezone, jobOperator, history,
                "Adds missing metadata (dimensions, format, color) for stored images", IMAGE_BACKFILL_PARAMETERS);
    }

    /**
     * Job for backfilling image metadata.
     */
    @Bean
    public Job imageMetadataBackfillJob(JobRepository jobRepository, @Qualifier("imageBackfillStep") Step imageBackfillStep,
            @Qualifier("stripTextMigrationStep") Step stripTextMigrationStep, JsonBatchExecutionTracker jsonBatchExecutionTracker) {

        return new JobBuilder("ImageMetadataBackfillJob", jobRepository).listener(jsonBatchExecutionTracker).start(imageBackfillStep).next(stripTextMigrationStep).build();
    }

    /**
     * Step that moves xkcd's alt text out of the transcript in older sidecars.
     */
    @Bean
    public Step stripTextMigrationStep(JobRepository jobRepository, PlatformTransactionManager transactionManager) {
        return new StepBuilder("stripTextMigrationStep", jobRepository).tasklet((contribution, chunkContext) -> {
            int moved = stripTextMigrationService.moveXkcdAltText();
            if (moved > 0) {
                log.info("Strip text migration: moved the alt text out of the transcript in {} xkcd sidecars", moved);
            } else {
                log.debug("Strip text migration: nothing to move");
            }
            return RepeatStatus.FINISHED;
        }, transactionManager).build();
    }

    /**
     * Step for performing image metadata backfill.
     */
    @Bean
    public Step imageBackfillStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                                  @Qualifier("imageBackfillTasklet") Tasklet imageBackfillTasklet) {

        return new StepBuilder("imageBackfillStep", jobRepository).tasklet(imageBackfillTasklet, transactionManager).build();
    }

    /**
     * Tasklet that performs the actual image metadata backfill, comic by comic. A directory that belongs to no configured comic is skipped: its sidecars would be
     * written with a wrong id, and never again once the comic is configured. Accepts an optional "batchSize" job parameter to override the configured batch size.
     */
    @Bean
    @StepScope
    @Qualifier("imageBackfillTasklet")
    public Tasklet imageBackfillTasklet(@Value("#{jobParameters['batchSize']}") String batchSizeParam) {
        return (contribution, chunkContext) -> {
            int effectiveBatchSize = batchSizeParam != null ? Integer.parseInt(batchSizeParam) : batchSize;
            File cacheRoot = new File(cacheProperties.getLocation());
            int maxToProcess = effectiveBatchSize * 100; // Process up to 100 batches per run

            log.info("Starting image metadata backfill (cache: {}, batch size: {}, max images: {})",
                    cacheRoot.getAbsolutePath(), effectiveBatchSize, maxToProcess);

            long startTime = System.currentTimeMillis();

            if (!cacheRoot.exists() || !cacheRoot.isDirectory()) {
                log.warn("Cache directory does not exist or is not a directory: {}", cacheRoot.getAbsolutePath());
                return RepeatStatus.FINISHED;
            }
            Progress progress = new Progress(effectiveBatchSize, maxToProcess);
            Map<String, Comic> comicsByDirectory = comicsByDirectory();
            List<String> unmatched = new ArrayList<>();
            for (Path directory : comicDirectories(cacheRoot.toPath())) {
                String name = directory.getFileName().toString();
                Comic comic = comicsByDirectory.get(name.toLowerCase());
                if (comic == null) {
                    unmatched.add(name);
                } else if (!progress.limitReached()) {
                    backfillComic(directory, comic, progress);
                }
            }
            if (!unmatched.isEmpty()) {
                log.info("Skipped {} directories that belong to no configured comic: {}", unmatched.size(), unmatched);
            }

            if (progress.processed == 0) {
                log.info("Image metadata backfill: no images without metadata found");
            } else {
                long duration = System.currentTimeMillis() - startTime;
                log.info("Image metadata backfill complete. Processed {} images in {}ms ({} successful, {} failed)", progress.processed, duration, progress.successful, progress.failed);

                if (progress.limitReached()) {
                    log.info("Reached max limit of {} images per run. More images may need processing.", maxToProcess);
                }
            }

            return RepeatStatus.FINISHED;
        };
    }

    /**
     * The configured comics by directory name in lower case. Read on every run, so a comic added since startup is found.
     */
    private Map<String, Comic> comicsByDirectory() {
        return comicConfigurationService.loadComicConfig().getItems().values().stream()
                .collect(Collectors.toMap(comic -> ComicIdentifier.from(comic).getDirectoryName().toLowerCase(), Function.identity(), (first, _) -> first));
    }

    private static List<Path> comicDirectories(Path cacheRoot) throws IOException {
        try (Stream<Path> entries = Files.list(cacheRoot)) {
            return entries.filter(entry -> CacheLayout.isComicDirectory(entry.getFileName().toString())).filter(Files::isDirectory).sorted().toList();
        }
    }

    /**
     * Writes the missing sidecars of one comic, until the run's limit is reached. The NAS keeps its own thumbnails in an {@code @eaDir} at every level,
     * and a strip's images after its first are described in the first one's sidecar.
     */
    private void backfillComic(Path directory, Comic comic, Progress progress) throws IOException {
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
                String name = dir.getFileName().toString();
                return CacheLayout.SYNOLOGY_INDEX_DIRECTORY.equals(name) || CacheLayout.isExtraImagesDirectory(name) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (isStripImage(file) && !imageMetadataRepository.metadataExists(file.toString())) {
                    try {
                        backfillImageMetadata(file, comic);
                        progress.add(true);
                    } catch (Exception e) {
                        log.error("Failed to backfill metadata for {}", file.toAbsolutePath(), e);
                        progress.add(false);
                    }
                }
                return progress.limitReached() ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }
        });
    }

    /** How far a run has come. */
    @RequiredArgsConstructor
    private static final class Progress {
        private final int batchSize;
        private final int limit;
        private int processed;
        private int successful;
        private int failed;

        private void add(boolean success) {
            processed++;
            if (success) {
                successful++;
            } else {
                failed++;
            }
            if (processed % batchSize == 0) {
                log.info("Progress: {} images processed ({} successful, {} failed)", processed, successful, failed);
            }
        }

        private boolean limitReached() {
            return processed >= limit;
        }
    }

    /**
     * True for an image that isn't the comic's avatar.
     */
    private static boolean isStripImage(Path path) {
        String fileName = path.getFileName().toString().toLowerCase();
        return !"avatar.png".equals(fileName) && IMAGE_EXTENSIONS.stream().anyMatch(fileName::endsWith);
    }

    /**
     * Backfills metadata for a single image file.
     */
    private void backfillImageMetadata(Path imageFile, Comic comic) throws IOException {
        byte[] imageData = Files.readAllBytes(imageFile);

        ImageValidationResult validation = imageValidationService.validate(imageData);
        if (!validation.isValid()) {
            log.warn("Skipping invalid image during backfill: {} - {}", imageFile.toAbsolutePath(), validation.getErrorMessage());
            return;
        }

        String path = imageFile.toAbsolutePath().toString();
        ImageMetadata metadata = imageAnalysisService.analyzeImage(comic.getId(), comic.getName(), imageData, path, validation, null);
        List<StripImage> extraImages = ExtraStripImages.measure(imageFile);
        if (!extraImages.isEmpty()) {
            metadata = metadata.toBuilder().extraImages(extraImages).build();
        }

        // Returns false if the metadata is invalid (UNKNOWN format, 0 dimensions, etc.)
        if (!imageMetadataRepository.saveMetadata(metadata)) {
            throw new IOException(String.format("Metadata validation failed for %s: format=%s, dimensions=%dx%d, size=%d", imageFile.getFileName(), metadata.getFormat(),
                    metadata.getWidth(), metadata.getHeight(), metadata.getSizeInBytes()));
        }
        log.debug("Backfilled metadata for: {}", path);
    }
}
