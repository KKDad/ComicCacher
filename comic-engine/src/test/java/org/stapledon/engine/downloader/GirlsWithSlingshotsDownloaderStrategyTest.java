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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class GirlsWithSlingshotsDownloaderStrategyTest {

    private static final byte[] IMAGE = {1, 2, 3};
    private static final Comic COMIC = Comic.builder().id(42).name("Girls with Slingshots").source("girlswithslingshots").build();
    private static final String BASE = "https://www.girlswithslingshots.com/comic/";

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
        strategy = new StubbedStrategy(webInspector, imageValidationService, userAgentService, throttleService,
                Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneOffset.UTC));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "gws500   | GWS500          |",
        "gws-500  | GWS #500        |",
        "gws-500  | Mustache rides  | Mustache rides"
    })
    void downloadsAStripFromWhicheverAddressHasIt(String slug, String title, String altText) {
        strategy.pages.put(BASE + slug, stripPage(title, "June 20, 2008"));
        validImage();

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 500);

        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getStripNumber()).isEqualTo(500);
        assertThat(result.getActualDate()).isEqualTo(LocalDate.of(2008, 6, 20));
        assertThat(result.getText().altText()).isEqualTo(altText);
        assertThat(strategy.urls).last().isEqualTo("https://www.girlswithslingshots.com/comics/GWS%20500.jpg");
    }

    @Test
    void theRunHasEnded() {
        assertThat(strategy.runEnded()).isTrue();
        assertThat(strategy.movesTakenDates()).isTrue();
    }

    @Test
    void takesTheLastStripOfTheRunAsTheLatest() {
        strategy.pages.put(BASE + "gws-2008", stripPage("GWS2008", "March 12, 2015"));
        validImage();

        ComicDownloadResult result = strategy.downloadLatestStrip(COMIC);

        assertThat(result.getStripNumber()).isEqualTo(2008);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2009})
    void asksForNothingOutsideTheRun(int stripNumber) {
        ComicDownloadResult result = strategy.downloadStrip(COMIC, stripNumber);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"200", "404"})
    void reportsAStripAtNeitherAddressAsUnavailable(int status) {
        strategy.missingStatus = status;

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 77);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).containsExactly(BASE + "gws77", BASE + "gws-77");
    }

    @Test
    void doesNotTryTheOtherAddressAfterBeingRefused() {
        strategy.missingStatus = 403;

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 77);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.BLOCKED);
        assertThat(strategy.urls).containsExactly(BASE + "gws77");
    }

    @Test
    void reportsAStripWithNoPostingDateAsAnError() {
        strategy.pages.put(BASE + "gws5", "<img id=\"cc-comic\" src=\"/comics/GWS005.jpg\">");

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 5);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    private void validImage() {
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.JPEG, 900, 400, IMAGE.length));
    }

    private static String stripPage(String title, String posted) {
        return "<img title=\"" + title + "\" src=\"/comics/GWS 500.jpg\" id=\"cc-comic\"><div class=\"cc-publishtime\">Posted " + posted + " at 02:01 am</div>";
    }

    /** Serves canned pages and records URLs; any other address is an empty page, or {@code missingStatus} when that is an error. */
    private static final class StubbedStrategy extends GirlsWithSlingshotsDownloaderStrategy {

        private final List<String> urls = new ArrayList<>();
        private final Map<String, String> pages = new HashMap<>();
        private int missingStatus = 200;

        StubbedStrategy(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService, Clock clock) {
            super(webInspector, imageValidationService, userAgentService, throttleService, clock);
        }

        @Override
        Document fetchPage(String url) throws IOException {
            urls.add(url);
            if (!pages.containsKey(url) && missingStatus != 200) {
                throw new HttpStatusException("HTTP error fetching URL", missingStatus, url);
            }
            return Jsoup.parse(pages.getOrDefault(url, ""), url);
        }

        @Override
        protected byte[] downloadImageData(String imageUrl) throws IOException {
            urls.add(imageUrl);
            return IMAGE;
        }
    }
}
