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

import java.awt.Color;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class SchlockMercenaryDownloaderStrategyTest {

    private static final Comic COMIC = Comic.builder().id(42).name("Schlock Mercenary").source("schlockmercenary").build();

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
    void setUp() throws IOException {
        strategy = new StubbedStrategy(webInspector, imageValidationService, userAgentService, throttleService,
                Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneOffset.UTC), VerticalImageStackTest.png(4, 2, Color.BLACK));
    }

    @ParameterizedTest
    @CsvSource({"1, 2000-06-12", "1428, 2004-05-09", "7348, 2020-07-24"})
    void numbersStripsByTheDayOfTheRun(int stripNumber, LocalDate date) {
        strategy.html = page(date, "/strip/1/0/a.jpg");
        validImage();

        ComicDownloadResult result = strategy.downloadStrip(COMIC, stripNumber);

        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getStripNumber()).isEqualTo(stripNumber);
        assertThat(result.getActualDate()).isEqualTo(date);
        assertThat(result.getText().transcript()).isEqualTo("NARRATOR: Once.\nSCHLOCK: Ow.");
        assertThat(strategy.urls).containsExactly("https://www.schlockmercenary.com/" + date, "https://www.schlockmercenary.com/strip/1/0/a.jpg");
    }

    @Test
    void theRunHasEnded() {
        assertThat(strategy.runEnded()).isTrue();
    }

    @Test
    void takesTheLastDayOfTheStoryAsTheLatest() {
        strategy.html = page(LocalDate.of(2020, 7, 24), "/strip/7348/0/a.jpg", "/strip/7348/1/b.jpg");
        validImage();

        ComicDownloadResult result = strategy.downloadLatestStrip(COMIC);

        assertThat(result.getStripNumber()).isEqualTo(7348);
        assertThat(strategy.urls).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 7349})
    void asksForNothingOutsideTheRun(int stripNumber) {
        ComicDownloadResult result = strategy.downloadStrip(COMIC, stripNumber);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).isEmpty();
    }

    @Test
    void doesNotTakeAnotherDaysStrip() {
        strategy.html = page(LocalDate.of(2004, 5, 8), "/strip/1427/0/a.jpg");

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 1428);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(strategy.urls).hasSize(1);
    }

    private void validImage() {
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 4, 4, 10));
    }

    private static String page(LocalDate date, String... images) {
        StringBuilder html = new StringBuilder("<div class=\"strip-images\"><div class=\"strip-image-wrapper\" id=\"strip-" + date + "\">");
        for (String image : images) {
            html.append("<img src=\"").append(image).append("\"/>");
        }
        return html.append("</div></div><img class=\"preload-image\" src=\"/strip/next.jpg\"/>")
                .append("<div class=\"transcript\"><h3>Transcript</h3><p><b>NARRATOR</b>: Once.</p><p></p><p>SCHLOCK: Ow.</p></div>")
                .toString();
    }

    /** Serves a canned page and image and records URLs. */
    private static final class StubbedStrategy extends SchlockMercenaryDownloaderStrategy {

        private final List<String> urls = new ArrayList<>();
        private final byte[] image;
        private String html;

        StubbedStrategy(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService, Clock clock, byte[] image) {
            super(webInspector, imageValidationService, userAgentService, throttleService, clock);
            this.image = image;
        }

        @Override
        Document fetchPage(String url) throws IOException {
            urls.add(url);
            return Jsoup.parse(html, url);
        }

        @Override
        protected byte[] downloadImageData(String imageUrl) throws IOException {
            urls.add(imageUrl);
            return image;
        }
    }
}
