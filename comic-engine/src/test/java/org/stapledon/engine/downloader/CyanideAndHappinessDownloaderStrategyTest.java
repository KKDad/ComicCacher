package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.stapledon.common.config.properties.DownloaderProperties;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class CyanideAndHappinessDownloaderStrategyTest {

    private static final byte[] IMAGE = {1, 2, 3};
    private static final String ARCHIVE = """
            {"props": {"pageProps": {"comicArchiveData": {
              "2005": {"0": [{"file": "Rob/ass (1).jpg?t=6C2A15", "file_static": null, "publish_at": "2005-01-27 00:01:00"}]},
              "2026": {"11": [
                {"file": null, "file_static": "https://static.explosm.net/2026/12/20/later.png", "publish_at": "2026-12-20 20:12:29"},
                {"file": null, "file_static": "https://static.explosm.net/2026/12/20/earlier.png", "publish_at": "2026-12-20 09:00:00"}]}
            }}}}
            """;

    @Mock
    private InspectorService webInspector;

    @Mock
    private ValidationService imageValidationService;

    @Mock
    private UserAgentService userAgentService;

    @Mock
    private SourceThrottleService throttleService;

    private StubbedStrategy strategy;

    @BeforeEach
    void setUp() {
        DownloaderProperties properties = DownloaderProperties.builder()
                .sources(Map.of("cyanideandhappiness", DownloaderProperties.Source.builder().rememberArchiveMinutes(60).build()))
                .build();
        strategy = new StubbedStrategy(webInspector, imageValidationService, userAgentService, throttleService, properties,
                Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneOffset.UTC));
    }

    @ParameterizedTest
    @CsvSource({
        "2005-01-27, https://files.explosm.net/comics/Rob/ass%20(1).jpg?t=6C2A15",
        // Two strips that day: the later one
        "2026-12-20, https://static.explosm.net/2026/12/20/later.png"
    })
    void downloadsTheImageTheArchiveNamesForTheDate(LocalDate date, String imageUrl) {
        strategy.html = page(ARCHIVE);
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 900, 600, IMAGE.length));

        ComicDownloadResult result = strategy.downloadStrip(request(date));

        assertThat(result.isSuccessful()).isTrue();
        assertThat(strategy.urls).containsExactly("https://explosm.net/comics", imageUrl);
    }

    @Test
    void readsTheArchiveOnceForSeveralStrips() {
        strategy.html = page(ARCHIVE);
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 900, 600, IMAGE.length));

        strategy.downloadStrip(request(LocalDate.of(2026, 12, 20)));
        strategy.downloadStrip(request(LocalDate.of(2005, 1, 27)));

        assertThat(strategy.urls.stream().filter("https://explosm.net/comics"::equals)).hasSize(1);
    }

    @Test
    void reportsADateWithNoStripAsUnavailable() {
        strategy.html = page(ARCHIVE);

        ComicDownloadResult result = strategy.downloadStrip(request(LocalDate.of(2026, 12, 19)));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).containsExactly("https://explosm.net/comics");
    }

    @Test
    void readsTheArchiveAgainAfterAnImageItListsIsGone() {
        strategy.html = page(ARCHIVE);
        strategy.imageMissing = true;

        ComicDownloadResult first = strategy.downloadStrip(request(LocalDate.of(2026, 12, 20)));
        strategy.downloadStrip(request(LocalDate.of(2026, 12, 20)));

        assertThat(first.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls.stream().filter("https://explosm.net/comics"::equals)).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<title>No data</title>",
        "<script id=\"__NEXT_DATA__\">{\"props\": {\"pageProps\": {}}}</script>",
        "<script id=\"__NEXT_DATA__\">{\"props\": {\"pageProps\": {\"comicArchiveData\": {}}}}</script>"
    })
    void reportsAPageWithoutTheArchiveAsAnError(String html) {
        strategy.html = html;

        ComicDownloadResult result = strategy.downloadStrip(request(LocalDate.of(2026, 12, 20)));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    private static String page(String data) {
        return "<script id=\"__NEXT_DATA__\" type=\"application/json\">" + data + "</script>";
    }

    private static ComicDownloadRequest request(LocalDate date) {
        return ComicDownloadRequest.builder()
                .comicId(42)
                .comicName("Cyanide & Happiness")
                .source("cyanideandhappiness")
                .sourceIdentifier("cyanideandhappiness")
                .date(date)
                .build();
    }

    /** Serves a canned archive page and image, recording URLs; images answer 404 when {@code imageMissing}. */
    private static final class StubbedStrategy extends CyanideAndHappinessDownloaderStrategy {

        private final List<String> urls = new ArrayList<>();
        private String html;
        private boolean imageMissing;

        StubbedStrategy(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService, DownloaderProperties properties, Clock clock) {
            super(webInspector, imageValidationService, userAgentService, throttleService, properties, clock);
        }

        @Override
        Document fetchPage(String url) throws IOException {
            urls.add(url);
            return Jsoup.parse(html, url);
        }

        @Override
        protected byte[] downloadImageData(String imageUrl) throws IOException {
            urls.add(imageUrl);
            if (imageMissing) {
                throw new HttpStatusException("HTTP error fetching image", 404, imageUrl);
            }
            return IMAGE;
        }
    }
}
