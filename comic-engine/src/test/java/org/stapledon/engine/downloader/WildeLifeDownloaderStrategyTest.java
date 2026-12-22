package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.stapledon.common.config.properties.DownloaderProperties;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class WildeLifeDownloaderStrategyTest {

    private static final byte[] IMAGE = {1, 2, 3};

    @Mock
    private InspectorService webInspector;

    @Mock
    private ValidationService imageValidationService;

    @Mock
    private UserAgentService userAgentService;

    @Mock
    private SourceThrottleService throttleService;

    @Mock
    private Clock clock;

    @Test
    void readsItsOwnSitesArchiveAndPages() {
        List<String> urls = new ArrayList<>();
        DownloaderProperties properties = DownloaderProperties.builder().sources(Map.of()).build();
        WildeLifeDownloaderStrategy strategy = new WildeLifeDownloaderStrategy(webInspector, imageValidationService, userAgentService, throttleService,
                properties, clock) {
            @Override
            Document fetchArchivePage(String url) {
                urls.add(url);
                return Jsoup.parse("<select><option value=\"comic/1687\">December 21, 2026 - 1687</select>", url);
            }

            @Override
            Document fetchPage(String url) {
                urls.add(url);
                return Jsoup.parse("<img title=\"hm >.>\" src=\"/comics/1687.png\" id=\"cc-comic\">"
                        + "<div class=\"cc-publishtime\">Posted December 21, 2026 at 05:56 am</div>", url);
            }

            @Override
            protected byte[] downloadImageData(String imageUrl) throws IOException {
                urls.add(imageUrl);
                return IMAGE;
            }
        };
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 900, 1300, IMAGE.length));

        ComicDownloadResult result = strategy.downloadComic(ComicDownloadRequest.builder()
                .comicId(42)
                .comicName("Wilde Life")
                .source("wildelife")
                .sourceIdentifier("wildelife")
                .date(LocalDate.of(2026, 12, 21))
                .build());

        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getText().altText()).isEqualTo("hm >.>");
        assertThat(urls).containsExactly("https://www.wildelifecomic.com/comic/archive", "https://www.wildelifecomic.com/comic/1687",
                "https://www.wildelifecomic.com/comics/1687.png");
    }

    @ParameterizedTest
    @CsvSource({"200, true", "500, false"})
    void refusesAnErrorStatusForItsArchive(int status, boolean usable) {
        DownloaderProperties properties = DownloaderProperties.builder().sources(Map.of()).build();
        WildeLifeDownloaderStrategy strategy = new WildeLifeDownloaderStrategy(webInspector, imageValidationService, userAgentService, throttleService,
                properties, clock);

        assertThat(strategy.archiveStatusIsUsable(status)).isEqualTo(usable);
    }
}
