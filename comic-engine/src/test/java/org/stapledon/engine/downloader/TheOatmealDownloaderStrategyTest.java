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
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripImageData;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;
import org.stapledon.common.util.GsonUtils;

@ExtendWith(MockitoExtension.class)
class TheOatmealDownloaderStrategyTest {

    private static final Comic COMIC = Comic.builder().id(42).name("The Oatmeal").source("theoatmeal").build();
    private static final String SITE = "https://theoatmeal.com";
    private static final String IMAGES = "https://s3.amazonaws.com/theoatmeal-img/comics/";

    @TempDir
    private Path tempDir;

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
        strategy = new StubbedStrategy(webInspector, imageValidationService, userAgentService, throttleService, tempDir);
        listPage(1, true, "fifth", "fourth");
        listPage(2, true, "third", "second");
        listPage(3, false, "first");
    }

    @Test
    void numbersTheWholeListFromTheOldestTheFirstTime() throws IOException {
        assertThat(strategy.latestStripNumber()).contains(5);

        assertThat(strategy.urls).containsExactly(list(1), list(2), list(3));
        assertThat(Files.readString(tempDir.resolve("theoatmeal-comics.json"))).contains("first", "fifth");
    }

    @Test
    void numbersNewComicsAfterTheKnownOnesAndReadsNoFurtherThanNeeded() {
        strategy.latestStripNumber();
        strategy.urls.clear();
        listPage(1, true, "seventh", "sixth", "fifth");

        assertThat(strategy.latestStripNumber()).contains(7);
        assertThat(strategy.urls).containsExactly(list(1));
    }

    @Test
    void aComicTakenOffTheSiteRenumbersNothing() {
        strategy.latestStripNumber();
        listPage(1, true, "sixth", "fourth");
        assertThat(strategy.latestStripNumber()).contains(6);

        listPage(1, true, "fourth", "third");
        assertThat(strategy.latestStripNumber()).contains(4);
    }

    @Test
    void numbersNothingFromAListReadOnlyInPart() {
        strategy.pages.remove(list(2));

        assertThat(strategy.latestStripNumber()).isEmpty();
        assertThat(tempDir.resolve("theoatmeal-comics.json")).doesNotExist();
    }

    @Test
    void reportsAListWithoutComics() {
        listPage(1, false);

        assertThat(strategy.latestStripNumber()).isEmpty();
        assertThat(strategy.downloadLatestStrip(COMIC).getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    @Test
    void takesEveryImageOfAComicAndDatesItByTheFirst() {
        validImage();
        comicPage("fifth", "<img src='%sfifth/1.png' alt='Title'/><img src='%sfifth/2.png' alt=''/><img src='%sfifth/3.png' alt='End'/>");

        ComicDownloadResult result = strategy.downloadLatestStrip(COMIC);

        assertThat(result.getStripNumber()).isEqualTo(5);
        assertThat(result.getActualDate()).isEqualTo(LocalDate.of(2022, 2, 13));
        assertThat(result.getText().altText()).isEqualTo("Title");
        assertThat(result.getExtraImages()).extracting(StripImageData::altText).containsExactly(null, "End");
        assertThat(strategy.urls).endsWith(SITE + "/comics/fifth", IMAGES + "fifth/1.png", IMAGES + "fifth/2.png", IMAGES + "fifth/3.png");
        assertThat(strategy.movesTakenDates()).isTrue();
        assertThat(strategy.publishesIrregularly()).isTrue();
    }

    @Test
    void findsAComicByItsNumber() {
        validImage();
        comicPage("second", "<img src='%ssecond/1.png'/>");

        assertThat(strategy.downloadStrip(COMIC, 2).getStripNumber()).isEqualTo(2);
        assertThat(strategy.downloadStrip(COMIC, 2).isSuccessful()).isTrue();
        assertThat(strategy.urls).filteredOn(url -> url.contains("c2index")).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 6})
    void hasNoOtherNumbers(int stripNumber) {
        assertThat(strategy.downloadStrip(COMIC, stripNumber).getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
    }

    @Test
    void aPageWithoutComicImagesIsUnavailable() {
        comicPage("third", "<img src='https://s3.amazonaws.com/theoatmeal-img/thumbnails/third_big.png'/>");

        assertThat(strategy.downloadStrip(COMIC, 3).getFailureKind()).isEqualTo(FailureKind.UNAVAILABLE);
    }

    @Test
    void neverDatesAComicByTheDayItWasFetched() {
        strategy.lastModified = Optional.empty();
        comicPage("third", "<img src='%sthird/1.png'/>");

        assertThat(strategy.downloadStrip(COMIC, 3).getFailureKind()).isEqualTo(FailureKind.ERROR);
    }

    @Test
    void takesTheSitesIconAsAvatar() {
        validImage();

        assertThat(strategy.downloadAvatar(42, "The Oatmeal", "theoatmeal")).isPresent();
        assertThat(strategy.urls).singleElement().asString().endsWith("apple-icon-180x180.png");
    }

    private void validImage() {
        when(imageValidationService.validate(any())).thenReturn(ImageValidationResult.success(ImageFormat.PNG, 4, 4, 10));
    }

    private static String list(int page) {
        return SITE + "/c2index/page:" + page;
    }

    private void listPage(int page, boolean more, String... names) {
        StringBuilder html = new StringBuilder("<a href='/blog'>Blog</a><a href='/blog/post'>Post</a>");
        for (String name : names) {
            html.append("<a href='/comics/").append(name).append("'><img/></a><a href='/comics/").append(name).append("'>").append(name).append("</a>");
        }
        if (more) {
            html.append("<a href='/c2index/page:").append(page + 1).append("'>Next</a>");
        }
        strategy.pages.put(list(page), html.toString());
    }

    private void comicPage(String name, String images) {
        strategy.pages.put(SITE + "/comics/" + name, images.replace("%s", IMAGES) + "<img src='https://s3.amazonaws.com/theoatmeal-img/thumbnails/other.png'/>");
    }

    /** Serves canned pages and images and records URLs. */
    private static final class StubbedStrategy extends TheOatmealDownloaderStrategy {

        private final List<String> urls = new ArrayList<>();
        private final Map<String, String> pages = new HashMap<>();
        private Optional<Instant> lastModified = Optional.of(Instant.parse("2022-02-14T03:00:00Z"));

        StubbedStrategy(InspectorService webInspector, ValidationService imageValidationService, UserAgentService userAgentService,
                SourceThrottleService throttleService, Path cache) {
            super(webInspector, imageValidationService, userAgentService, throttleService,
                    Clock.fixed(Instant.parse("2026-12-22T12:00:00Z"), ZoneId.of("America/Toronto")),
                    CacheProperties.builder().location(cache.toString()).build(), GsonUtils.createGson());
        }

        @Override
        Document fetchPage(String url) throws IOException {
            urls.add(url);
            if (!pages.containsKey(url)) {
                throw new HttpStatusException("Not found", 500, url);
            }
            return Jsoup.parse(pages.get(url), url);
        }

        @Override
        protected FetchedImage downloadImage(String imageUrl) throws IOException {
            urls.add(imageUrl);
            return new FetchedImage(new byte[] {1}, lastModified);
        }
    }
}
