package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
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
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class CtrlAltDelDownloaderStrategyTest {

    private static final byte[] IMAGE = {1, 2, 3};
    private static final String MONTH_URL = "https://cad-comic.com/comic/?comic_month=202608";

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
                .sources(Map.of("ctrlaltdel", DownloaderProperties.Source.builder().rememberArchiveMinutes(60).build()))
                .build();
        strategy = new StubbedStrategy(webInspector, imageValidationService, userAgentService, throttleService, properties,
                Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneOffset.UTC));
        strategy.month = list(
                strip("August 19, 2026", "locked_tier_1", "#"),
                strip("August 17, 2026", "unlocked", "/comic/later/"),
                strip("August 17, 2026", "unlocked", "/comic/earlier/"),
                strip("August 14, 2026", "locked_tier_1", "#"),
                strip("August 14, 2026", "unlocked", "/comic/free/"));
    }

    @ParameterizedTest
    @CsvSource({
        "2026-08-17, 'August 17, 2026', https://cad-comic.com/comic/later/",
        "2026-08-14, 'August 14, 2026', https://cad-comic.com/comic/free/"
    })
    void downloadsTheFreeStripOfTheDate(LocalDate date, String shown, String pageUrl) {
        strategy.page = stripPage(shown);
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.WEBP, 625, 967, IMAGE.length));

        ComicDownloadResult result = strategy.downloadStrip(request(date));

        assertThat(result.isSuccessful()).isTrue();
        assertThat(strategy.urls).containsExactly(MONTH_URL, pageUrl, "https://cad-comic.com/comic-image/1/?token=t");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // Still for patrons only
        "2026-08-19",
        // Nothing published
        "2026-08-18"
    })
    void asksForNoPageWhenTheDateHasNoFreeStrip(LocalDate date) {
        ComicDownloadResult result = strategy.downloadStrip(request(date));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).containsExactly(MONTH_URL);
    }

    @Test
    void treatsAMonthWithNoComicsAsUnavailable() {
        strategy.month = "<div id=\"archive_results\"><p>No comics found for the selected filters.</p></div>";

        ComicDownloadResult result = strategy.downloadStrip(request(LocalDate.of(2026, 8, 17)));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
    }

    @Test
    void reportsAPageWithoutTheListAsAnError() {
        strategy.month = "<title>Something else</title>";

        ComicDownloadResult result = strategy.downloadStrip(request(LocalDate.of(2026, 8, 17)));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<p class=\"comic-main-date\">August 14, 2026</p><img src=\"/comic-image/1/?token=t\">",
        "<p class=\"comic-main-date\">August 17, 2026</p>"
    })
    void reportsAStripPageWithAnotherDateOrNoImageAsAnError(String page) {
        strategy.page = page;

        ComicDownloadResult result = strategy.downloadStrip(request(LocalDate.of(2026, 8, 17)));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    @ParameterizedTest
    @CsvSource({"2026-08-19, true", "2026-08-18, false", "2026-08-17, false", "2026-08-14, false"})
    void tellsFromTheMonthsListWhichStripsAreHeldBack(LocalDate date, boolean heldBack) throws IOException {
        assertThat(strategy.isHeldBack(date)).isEqualTo(heldBack);

        assertThat(strategy.urls).containsExactly(MONTH_URL);
        verify(throttleService).await("ctrlaltdel");
    }

    @Test
    void holdsStripsBackForSixMonths() {
        assertThat(strategy.releaseDelayDays()).isEqualTo(190);
    }

    private static String list(String... strips) {
        return "<div id=\"archive_results\">" + String.join("", strips) + "</div>";
    }

    private static String strip(String date, String lock, String href) {
        return "<div class=\"acomic\"><div class=\"comic-wrapper\" data-lock-status=\"" + lock + "\"><a href=\"" + href
                + "\" class=\"comic-thumbnail-link\"></a><p class=\"adate\">" + date + "</p></div></div>";
    }

    private static String stripPage(String date) {
        return "<p class=\"comic-main-date\">" + date + "</p><img src=\"/comic-image/1/?token=t\">";
    }

    private static ComicDownloadRequest request(LocalDate date) {
        return ComicDownloadRequest.builder()
                .comicId(42)
                .comicName("Ctrl+Alt+Del")
                .source("ctrlaltdel")
                .sourceIdentifier("ctrlaltdel")
                .date(date)
                .build();
    }

    /** Serves a canned month list and strip page and records URLs. */
    private static final class StubbedStrategy extends CtrlAltDelDownloaderStrategy {

        private final List<String> urls = new ArrayList<>();
        private String month;
        private String page;

        StubbedStrategy(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService, DownloaderProperties properties, Clock clock) {
            super(webInspector, imageValidationService, userAgentService, throttleService, properties, clock);
        }

        @Override
        Document fetchPage(String url) throws IOException {
            urls.add(url);
            return Jsoup.parse(url.contains("comic_month") ? month : page, url);
        }

        @Override
        protected byte[] downloadImageData(String imageUrl) throws IOException {
            urls.add(imageUrl);
            return IMAGE;
        }
    }
}
