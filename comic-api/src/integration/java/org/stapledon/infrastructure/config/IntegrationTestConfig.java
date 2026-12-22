package org.stapledon.infrastructure.config;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.stapledon.common.dto.ComicItem;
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
 * Beans shared by the integration tests. The batch jobs are switched off in {@code application-integration.properties}, so there are no schedulers.
 */
@Configuration
@Profile("integration")
public class IntegrationTestConfig {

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
