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
class SmbcDownloaderStrategyTest {

    private static final byte[] IMAGE = {1, 2, 3};
    private static final String ARCHIVE = """
            <select name="comic"><option value="">Select a comic...
            <option value="comic/2002-09-05">September 5, 2002 - 2002-09-05
            <option value="comic/draft">December 21, 2026 - Draft
            <option value="comic/math-6">December 21, 2026 - Math - part 2
            </select>
            """;

    @Mock
    private InspectorService webInspector;

    @Mock
    private ValidationService imageValidationService;

    @Mock
    private UserAgentService userAgentService;

    @Mock
    private SourceThrottleService throttleService;

    private StubbedSmbc strategy;

    @BeforeEach
    void setUp() {
        DownloaderProperties properties = DownloaderProperties.builder()
                .sources(Map.of("smbc", DownloaderProperties.Source.builder().rememberArchiveMinutes(60).build()))
                .build();
        strategy = new StubbedSmbc(webInspector, imageValidationService, userAgentService, throttleService, properties,
                Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneOffset.UTC));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "2002-09-05 | September 5, 2002 | https://www.smbc-comics.com/comic/2002-09-05",
        // Two strips that day: the later one
        "2026-12-21 | December 21, 2026 | https://www.smbc-comics.com/comic/math-6"
    })
    void downloadsTheStripFromThePageTheArchiveNames(LocalDate date, String posted, String pageUrl) {
        strategy.html = stripPage(posted);
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.WEBP, 684, 1600, IMAGE.length));

        ComicDownloadResult result = strategy.downloadComic(request(date));

        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getText().altText()).isEqualTo("Hover text");
        assertThat(strategy.urls).containsExactly("https://www.smbc-comics.com/comic/archive", pageUrl, "https://www.smbc-comics.com/comics/old%20strip.gif");
    }

    @Test
    void reportsADateWithNoStripAsUnavailable() {
        ComicDownloadResult result = strategy.downloadComic(request(LocalDate.of(2026, 12, 20)));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).containsExactly("https://www.smbc-comics.com/comic/archive");
    }

    @Test
    void doesNotStoreAPageDatedAnotherDayAndReadsTheArchiveAgain() {
        strategy.html = stripPage("December 18, 2026");

        ComicDownloadResult first = strategy.downloadComic(request(LocalDate.of(2026, 12, 21)));
        strategy.downloadComic(request(LocalDate.of(2026, 12, 21)));

        assertThat(first.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls.stream().filter("https://www.smbc-comics.com/comic/archive"::equals)).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<div class=\"cc-publishtime\">Posted December 21, 2026 at 11:30 am</div>",
        "<img id=\"cc-comic\" src=\"/comics/a.webp\">"
    })
    void reportsAPageMissingTheImageOrItsDateAsAnError(String html) {
        strategy.html = html;

        ComicDownloadResult result = strategy.downloadComic(request(LocalDate.of(2026, 12, 21)));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    @Test
    void reportsAListedPageThatIsGoneAsUnavailable() {
        strategy.pageStatus = 404;

        ComicDownloadResult result = strategy.downloadComic(request(LocalDate.of(2026, 12, 21)));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(result.getHttpStatus()).isEqualTo(404);
    }

    @ParameterizedTest
    @CsvSource({"200, true", "500, true", "403, false", "404, false", "429, false"})
    void acceptsTheErrorStatusItsArchiveComesWith(int status, boolean usable) {
        assertThat(strategy.archiveStatusIsUsable(status)).isEqualTo(usable);
    }

    private static String stripPage(String posted) {
        return "<img title=\"Hover text\" src=\"https://www.smbc-comics.com/comics/old strip.gif\" id=\"cc-comic\" />"
                + "<div class=\"cc-publishtime\">Posted " + posted + " at 12:00 am</div>";
    }

    private static ComicDownloadRequest request(LocalDate date) {
        return ComicDownloadRequest.builder()
                .comicId(42)
                .comicName("SMBC")
                .source("smbc")
                .sourceIdentifier("smbc")
                .date(date)
                .build();
    }

    /** Serves a canned archive and strip page and records URLs; strip pages answer {@code pageStatus} when set. */
    private static final class StubbedSmbc extends SmbcDownloaderStrategy {

        private final List<String> urls = new ArrayList<>();
        private String html;
        private int pageStatus;

        StubbedSmbc(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService, DownloaderProperties properties, Clock clock) {
            super(webInspector, imageValidationService, userAgentService, throttleService, properties, clock);
        }

        @Override
        Document fetchPage(String url) throws IOException {
            urls.add(url);
            if (pageStatus != 0) {
                throw new HttpStatusException("HTTP error fetching URL", pageStatus, url);
            }
            return Jsoup.parse(html, url);
        }

        @Override
        Document fetchArchivePage(String url) {
            urls.add(url);
            return Jsoup.parse(ARCHIVE, url);
        }

        @Override
        protected byte[] downloadImageData(String imageUrl) throws IOException {
            urls.add(imageUrl);
            return IMAGE;
        }
    }
}
