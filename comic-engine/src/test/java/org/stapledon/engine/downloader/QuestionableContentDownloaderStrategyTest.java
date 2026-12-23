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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class QuestionableContentDownloaderStrategyTest {

    private static final byte[] IMAGE = {1, 2, 3};
    private static final Comic COMIC = Comic.builder().id(42).name("Questionable Content").source("questionablecontent").build();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T11:00:00Z"), ZoneId.of("America/Toronto"));

    @Mock
    private InspectorService webInspector;

    @Mock
    private ValidationService imageValidationService;

    @Mock
    private UserAgentService userAgentService;

    @Mock
    private SourceThrottleService throttleService;

    private StubbedQuestionableContent strategy;

    @BeforeEach
    void setUp() {
        strategy = new StubbedQuestionableContent(webInspector, imageValidationService, userAgentService, throttleService);
    }

    @ParameterizedTest
    @CsvSource({
        "./comics/3251.jpg, 3251, https://www.questionablecontent.net/comics/3251.jpg, 2026-12-15T22:05:57Z, 2026-12-15",
        "https://www.questionablecontent.net/comics/5982.png, 5982, https://www.questionablecontent.net/comics/5982.png, 2026-12-15T01:47:11Z, 2026-12-14"
    })
    void datesAStripByItsImagesLastModifiedTimeInTheApplicationZone(String src, int number, String imageUrl, Instant modified, LocalDate date) {
        strategy.src = src;
        strategy.lastModified = Optional.of(modified);
        validImage();

        ComicDownloadResult result = strategy.downloadStrip(COMIC, number);

        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getActualDate()).isEqualTo(date);
        assertThat(result.getStripNumber()).isEqualTo(number);
        assertThat(strategy.urls).containsExactly("https://www.questionablecontent.net/view.php?comic=" + number, imageUrl);
    }

    @Test
    void readsTheLatestStripNumberFromTheFrontPage() {
        strategy.src = "https://www.questionablecontent.net/comics/5987.png";
        strategy.lastModified = Optional.of(Instant.parse("2026-12-21T21:06:25Z"));
        validImage();

        ComicDownloadResult result = strategy.downloadLatestStrip(COMIC);

        assertThat(result.getStripNumber()).isEqualTo(5987);
        assertThat(strategy.urls.getFirst()).isEqualTo("https://www.questionablecontent.net/");
    }

    @Test
    void failsRatherThanGuessingTheDateWhenTheServerGivesNone() {
        strategy.src = "./comics/100.png";

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 100);

        assertThat(result.isSuccessful()).isFalse();
        assertThat(result.getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    @Test
    void reportsAnImageThatIsNotANumberedStripAsUnavailable() {
        strategy.src = "./images/placeholder.png";

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 100);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
    }

    @Test
    void neverTakesAnotherStripForTheOneAskedFor() {
        strategy.src = "./comics/5987.png";
        strategy.lastModified = Optional.of(Instant.parse("2026-12-21T21:06:25Z"));

        ComicDownloadResult result = strategy.downloadStrip(COMIC, 100);

        assertThat(result.getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
        assertThat(result.getErrorMessage()).contains("#100", "#5987");
    }

    private void validImage() {
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 800, 1200, IMAGE.length));
    }

    private static final class StubbedQuestionableContent extends QuestionableContentDownloaderStrategy {

        private final List<String> urls = new ArrayList<>();
        private String src;
        private Optional<Instant> lastModified = Optional.empty();

        StubbedQuestionableContent(InspectorService webInspector, ValidationService imageValidationService,
                UserAgentService userAgentService, SourceThrottleService throttleService) {
            super(webInspector, imageValidationService, userAgentService, throttleService, CLOCK);
        }

        @Override
        Document fetchPage(String url) throws IOException {
            urls.add(url);
            return Jsoup.parse("<img id=\"strip\" src=\"" + src + "\">", url);
        }

        @Override
        protected FetchedImage downloadImage(String imageUrl) throws IOException {
            urls.add(imageUrl);
            return new FetchedImage(IMAGE, lastModified);
        }
    }
}
