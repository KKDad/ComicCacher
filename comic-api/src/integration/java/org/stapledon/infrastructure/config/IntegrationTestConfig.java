package org.stapledon.infrastructure.config;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.engine.batch.scheduler.DailyJobScheduler;
import org.stapledon.engine.downloader.ComicDownloaderStrategy;
import org.stapledon.engine.downloader.DailyComicDownloaderStrategy;
import org.stapledon.engine.source.ComicSource;
import org.stapledon.engine.source.StartDetector;
import org.stapledon.engine.source.StartInfo;

import org.mockito.Mockito;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;

/**
 * Configuration for integration tests. Provides mock beans for schedulers that are conditionally disabled in integration tests.
 *
 * <p>
 * Since schedulers are now created via JobConfig classes with @ConditionalOnProperty, we only need to mock them when running tests with jobs disabled.
 */
@Configuration
@Profile("integration")
public class IntegrationTestConfig {

    /**
     * Mock DailyJobScheduler for AvatarBackfillJob when disabled.
     */
    @Bean
    @ConditionalOnProperty(name = "batch.avatar-backfill.enabled", havingValue = "false")
    public DailyJobScheduler avatarBackfillJobScheduler() {
        return Mockito.mock(DailyJobScheduler.class);
    }

    /**
     * Mock DailyJobScheduler for ComicBackfillJob when disabled.
     */
    @Bean
    @ConditionalOnProperty(name = "batch.comic-backfill.enabled", havingValue = "false")
    public DailyJobScheduler comicBackfillJobScheduler() {
        return Mockito.mock(DailyJobScheduler.class);
    }

    /**
     * Mock DailyJobScheduler for ComicDownloadJob when disabled.
     */
    @Bean
    @ConditionalOnProperty(name = "batch.comic-download.enabled", havingValue = "false")
    public DailyJobScheduler comicDownloadJobScheduler() {
        return Mockito.mock(DailyJobScheduler.class);
    }

    /**
     * Mock DailyJobScheduler for ImageMetadataBackfillJob when disabled.
     */
    @Bean
    @ConditionalOnProperty(name = "batch.image-backfill.enabled", havingValue = "false")
    public DailyJobScheduler imageMetadataBackfillJobScheduler() {
        return Mockito.mock(DailyJobScheduler.class);
    }

    /**
     * Mock DailyJobScheduler for MetricsArchiveJob when disabled.
     */
    @Bean
    @ConditionalOnProperty(name = "batch.metrics-archive.enabled", havingValue = "false")
    public DailyJobScheduler metricsArchiveJobScheduler() {
        return Mockito.mock(DailyJobScheduler.class);
    }

    /**
     * Mock DailyJobScheduler for RetrievalRecordPurgeJob when disabled.
     */
    @Bean
    @ConditionalOnProperty(name = "batch.record-purge.enabled", havingValue = "false")
    public DailyJobScheduler retrievalRecordPurgeJobScheduler() {
        return Mockito.mock(DailyJobScheduler.class);
    }

    /**
     * A source that never touches the network, for the Sources page tests.
     */
    @Bean
    ComicSource stubSource() {
        DailyComicDownloaderStrategy downloader = Mockito.mock(DailyComicDownloaderStrategy.class);
        when(downloader.getSource()).thenReturn("stub");
        when(downloader.downloadAvatar(anyInt(), anyString(), anyString())).thenReturn(Optional.empty());
        return new ComicSource() {
            @Override
            public String id() {
                return "stub";
            }

            @Override
            public String displayName() {
                return "Stub Comics";
            }

            @Override
            public ComicDownloaderStrategy downloader() {
                return downloader;
            }

            @Override
            public String identifierFor(ComicItem comic) {
                return comic.getSourceIdentifier() != null ? comic.getSourceIdentifier() : comic.getName().toLowerCase().replace(" ", "");
            }

            @Override
            public String comicPageUrl(String identifier) {
                return "https://stub.example/" + identifier;
            }

            @Override
            public Set<String> imageHosts() {
                return Set.of();
            }

            @Override
            public Optional<StartDetector> startDetector() {
                return Optional.of(_ -> Optional.of(StartInfo.ofDate(LocalDate.of(2001, 1, 1))));
            }
        };
    }
}
