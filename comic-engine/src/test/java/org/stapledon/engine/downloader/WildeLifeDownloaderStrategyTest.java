package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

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
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class WildeLifeDownloaderStrategyTest {

    private static final byte[] IMAGE = {1, 2, 3};
    private static final String ARCHIVE_URL = "https://www.wildelifecomic.com/comic/archive";
    private static final String ARCHIVE = """
            <select name="comic"><option value="">Select a comic...
            <option value="comic/1">August 9, 2014 - 1
            <option value="comic/2-3">August 9, 2014 - 2-3
            <option value="comic/5">August 25, 2014 - 5
            <option value="comic/1687">December 21, 2026 - 1687
            </select>
            """;
    private static final ComicItem COMIC = ComicItem.builder().id(42).name("Wilde Life").source("wildelife").build();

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
                .sources(Map.of("wildelife", DownloaderProperties.Source.builder().rememberArchiveMinutes(60).build()))
                .build();
        strategy = new StubbedStrategy(webInspector, imageValidationService, userAgentService, throttleService, properties,
                Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneOffset.UTC));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        // Two pages that day, one number: the later page
        "1 | 2014-08-09 | August 9, 2014 | https://www.wildelifecomic.com/comic/2-3",
        "2 | 2014-08-25 | August 25, 2014 | https://www.wildelifecomic.com/comic/5",
        "3 | 2026-12-21 | December 21, 2026 | https://www.wildelifecomic.com/comic/1687"
    })
    void numbersStripsByTheDatesInTheArchive(int stripNumber, LocalDate date, String posted, String pageUrl) {
        strategy.html = stripPage(posted);
        validImage();

        ComicDownloadResult result = strategy.downloadStrip(COMIC, stripNumber);

        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getStripNumber()).isEqualTo(stripNumber);
        assertThat(result.getActualDate()).isEqualTo(date);
        assertThat(result.getText().altText()).isEqualTo("hm >.>");
        assertThat(strategy.urls).containsExactly(ARCHIVE_URL, pageUrl, "https://www.wildelifecomic.com/comics/old%20strip.png");
    }

    @Test
    void takesTheLastDateListedAsTheLatest() {
        strategy.html = stripPage("December 21, 2026");
        validImage();

        ComicDownloadResult result = strategy.downloadLatestStrip(COMIC);

        assertThat(result.getStripNumber()).isEqualTo(3);
        assertThat(result.getActualDate()).isEqualTo(LocalDate.of(2026, 12, 21));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 4})
    void reportsANumberOutsideTheArchiveAsUnavailable(int stripNumber) {
        ComicDownloadResult result = strategy.downloadStrip(COMIC, stripNumber);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).containsExactly(ARCHIVE_URL);
    }

    @Test
    void doesNotStoreAPageDatedAnotherDayAndReadsTheArchiveAgain() {
        strategy.html = stripPage("December 18, 2026");

        ComicDownloadResult first = strategy.downloadStrip(COMIC, 3);
        strategy.downloadStrip(COMIC, 3);

        assertThat(first.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls.stream().filter(ARCHIVE_URL::equals)).hasSize(2);
    }

    @Test
    void reportsAPageWithoutAStripAsAnError() {
        strategy.html = "<title>Something else</title>";

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 3);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    @Test
    void reportsAnArchiveListingNothingAsAnError() {
        strategy.archive = "<title>Something else</title>";

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 1);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    private void validImage() {
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 900, 1300, IMAGE.length));
    }

    private static String stripPage(String posted) {
        return "<img title=\"hm >.>\" src=\"/comics/old strip.png\" id=\"cc-comic\"><div class=\"cc-publishtime\">Posted " + posted + " at 05:56 am</div>";
    }

    /** Serves a canned archive and strip page and records URLs. */
    private static final class StubbedStrategy extends WildeLifeDownloaderStrategy {

        private final List<String> urls = new ArrayList<>();
        private String html;
        private String archive = ARCHIVE;

        StubbedStrategy(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService, DownloaderProperties properties, Clock clock) {
            super(webInspector, imageValidationService, userAgentService, throttleService, properties, clock);
        }

        @Override
        Document fetchPage(String url) throws IOException {
            urls.add(url);
            return Jsoup.parse(url.equals(ARCHIVE_URL) ? archive : html, url);
        }

        @Override
        protected byte[] downloadImageData(String imageUrl) throws IOException {
            urls.add(imageUrl);
            return IMAGE;
        }
    }
}
