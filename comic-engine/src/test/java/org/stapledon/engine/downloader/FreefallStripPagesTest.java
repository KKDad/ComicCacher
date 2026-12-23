package org.stapledon.engine.downloader;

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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
import org.stapledon.engine.batch.BackfillConfigurationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Whole Freefall downloads from pages like the site's, including the ones with mistakes in their titles.
 */
@ExtendWith(MockitoExtension.class)
class FreefallStripPagesTest {

    private static final Comic COMIC = Comic.builder().id(7).name("Freefall").source("freefall").build();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-23T17:00:00Z"), ZoneId.of("America/Toronto"));

    @Mock
    private InspectorService webInspector;
    @Mock
    private ValidationService imageValidationService;
    @Mock
    private UserAgentService userAgentService;
    @Mock
    private SourceThrottleService throttleService;
    @Mock
    private BackfillConfigurationService backfillConfig;

    private StubbedFreefall strategy;

    @BeforeEach
    void setUp() {
        strategy = new StubbedFreefall(webInspector, imageValidationService, userAgentService, throttleService, backfillConfig);
        when(backfillConfig.getPreferColorForSource("freefall")).thenReturn(true);
    }

    @Test
    void findsTheImageByTheNumberAskedForNotTheTitles() {
        // The site's page of #2840 is titled as #2841, with its own image and date
        strategy.page(2840, "Freefall 02841  July 22, 2016");
        validImage();

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 2840);

        assertThat(result.getStripNumber()).isEqualTo(2840);
        assertThat(result.getActualDate()).isEqualTo(LocalDate.of(2016, 7, 22));
        assertThat(strategy.images).containsExactly("https://freefall.purrsia.com/ff2900/fc02840.png");
    }

    @Test
    void readsATitlesDateWithoutItsComma() {
        strategy.page(2065, "Freefall 02065  July 27 2011");
        validImage();

        assertThat(strategy.downloadStrip(COMIC, 2065).getActualDate()).isEqualTo(LocalDate.of(2011, 7, 27));
    }

    @ParameterizedTest
    @CsvSource({
        "'September 11, 2017', 'September 15, 2017', 2017-09-13",
        "'September 11, 2017', 'September 12, 2017', 2017-09-11",
        "'September 11, 2017', 'September 11, 2017', 2017-09-11"
    })
    void datesAStripWithAnUnreadableDateBetweenItsNeighbours(String before, String after, LocalDate expected) {
        strategy.page(3017, "Freefall 03017  " + before);
        strategy.page(3018, "Freefall 03018  Setember 13, 2017");
        strategy.page(3019, "Freefall 03019  " + after);
        validImage();

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 3018);

        assertThat(result.getActualDate()).isEqualTo(expected);
        assertThat(result.getStripNumber()).isEqualTo(3018);
    }

    @ParameterizedTest
    @CsvSource(value = {
        "NULL, 'September 15, 2017'",
        "'September 11, 2017', NULL",
        "'Setember 11, 2017', 'September 15, 2017'",
        "'September 15, 2017', 'September 11, 2017'"
    }, nullValues = "NULL")
    void failsRatherThanGuessingWhenTheNeighboursDontTell(String before, String after) {
        if (before != null) {
            strategy.page(3017, "Freefall 03017  " + before);
        }
        strategy.page(3018, "Freefall 03018  Setember 13, 2017");
        if (after != null) {
            strategy.page(3019, "Freefall 03019  " + after);
        }

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 3018);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
        assertThat(result.getErrorMessage()).contains("#3018", "date");
        assertThat(strategy.images).isEmpty();
    }

    @Test
    void aNeighbourTheSourceRefusesStopsTheDownloadAsARefusal() {
        strategy.page(3018, "Freefall 03018  Setember 13, 2017");
        strategy.missingStatus = 429;

        assertThat(strategy.downloadStrip(COMIC, 3018).getFailureKind()).isEqualTo(FailureKind.RATE_LIMITED);
    }

    private void validImage() {
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 982, 310, 3));
    }

    private static final class StubbedFreefall extends FreefallDownloaderStrategy {
        private final Map<String, String> pages = new HashMap<>();
        private final List<String> images = new ArrayList<>();
        private int missingStatus = 404;

        StubbedFreefall(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService, BackfillConfigurationService backfillConfig) {
            super(webInspector, imageValidationService, userAgentService, throttleService, backfillConfig, CLOCK);
        }

        void page(int number, String title) {
            String url = buildStripPageUrl(number);
            pages.put(url, "<title>" + title + "</title><img src=\"" + url.replace(BASE_URL, "").replace(".htm", ".png") + "\">");
        }

        @Override
        Document fetchPage(String url) throws IOException {
            if (!pages.containsKey(url)) {
                throw new HttpStatusException("HTTP error fetching URL", missingStatus, url);
            }
            return Jsoup.parse(pages.get(url), url);
        }

        @Override
        protected byte[] downloadImageData(String imageUrl) {
            images.add(imageUrl);
            return new byte[] {1, 2, 3};
        }
    }
}
