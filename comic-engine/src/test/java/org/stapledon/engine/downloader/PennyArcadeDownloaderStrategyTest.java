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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class PennyArcadeDownloaderStrategyTest {

    private static final byte[] IMAGE = {1, 2, 3};
    private static final String STRIP_IMAGE = "https://assets.penny-arcade.com/comics/20261221-0FGXXFFh.jpg";
    private static final LocalDate DATE = LocalDate.of(2026, 12, 21);

    @Mock
    private InspectorService webInspector;

    @Mock
    private ValidationService imageValidationService;

    @Mock
    private UserAgentService userAgentService;

    @Mock
    private SourceThrottleService throttleService;

    private StubbedPennyArcade strategy;

    @BeforeEach
    void setUp() {
        strategy = new StubbedPennyArcade(webInspector, imageValidationService, userAgentService, throttleService);
    }

    @ParameterizedTest
    @CsvSource({
        "1999-01-04, https://www.penny-arcade.com/comic/1999/01/04",
        "2026-12-21, https://www.penny-arcade.com/comic/2026/12/21"
    })
    void downloadsTheStripImageNamedByTheDatesPage(LocalDate date, String pageUrl) {
        strategy.html = ogImage(STRIP_IMAGE);
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.JPEG, 1050, 438, IMAGE.length));

        ComicDownloadResult result = strategy.downloadStrip(request(date));

        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getImageData()).isEqualTo(IMAGE);
        assertThat(strategy.urls).containsExactly(pageUrl, STRIP_IMAGE);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "<meta property=\"og:image\" content=\"https://assets.penny-arcade.com/img/logo_opengraph.jpg\">",
        "<title>No image</title>"
    })
    void reportsAPageWithoutAStripImageAsUnavailable(String html) {
        strategy.html = html;

        ComicDownloadResult result = strategy.downloadStrip(request(DATE));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).containsExactly("https://www.penny-arcade.com/comic/2026/12/21");
    }

    @Test
    void reportsARedirectToAnotherDateAsUnavailable() {
        strategy.html = ogImage(STRIP_IMAGE);
        strategy.location = "https://www.penny-arcade.com/comic/2026/12/18/latest";

        ComicDownloadResult result = strategy.downloadStrip(request(DATE));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).containsExactly("https://www.penny-arcade.com/comic/2026/12/21");
    }

    @Test
    void reportsADateWithNoStripAsUnavailable() {
        strategy.missing = true;

        ComicDownloadResult result = strategy.downloadStrip(request(LocalDate.of(2026, 12, 22)));

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(result.getHttpStatus()).isEqualTo(404);
    }

    private static String ogImage(String url) {
        return "<meta property=\"og:image\" content=\"" + url + "\">";
    }

    private static ComicDownloadRequest request(LocalDate date) {
        return ComicDownloadRequest.builder()
                .comicId(42)
                .comicName("Penny Arcade")
                .source("pennyarcade")
                .sourceIdentifier("pennyarcade")
                .date(date)
                .build();
    }

    /** Serves a canned page as if redirected to the strip's slug (or {@code location}) and records URLs; answers 404 when {@code missing}. */
    private static final class StubbedPennyArcade extends PennyArcadeDownloaderStrategy {

        private final List<String> urls = new ArrayList<>();
        private String html;
        private String location;
        private boolean missing;

        StubbedPennyArcade(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService) {
            super(webInspector, imageValidationService, userAgentService, throttleService);
        }

        @Override
        Document fetchPage(String url) throws IOException {
            urls.add(url);
            if (missing) {
                throw new HttpStatusException("HTTP error fetching URL", 404, url);
            }
            return Jsoup.parse(html, location != null ? location : url + "/a-slug");
        }

        @Override
        protected byte[] downloadImageData(String imageUrl) throws IOException {
            urls.add(imageUrl);
            return IMAGE;
        }
    }
}
