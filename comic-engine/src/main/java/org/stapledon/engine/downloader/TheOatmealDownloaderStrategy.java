package org.stapledon.engine.downloader;

import com.google.gson.Gson;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.StripImageData;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;
import org.stapledon.common.util.JsonStateFile;
import org.stapledon.common.util.NfsFileOperations;

/**
 * Strategy implementation for downloading The Oatmeal (theoatmeal.com). The site names its comics and gives neither numbers nor dates, so they are
 * numbered here from the site's list, the oldest being 1, and the names are kept in {@value #COMICS_FILENAME}. New comics are only ever added at the end,
 * so one that is taken off the site doesn't renumber the rest. A comic is one to about fifty images, and is dated by the first one's
 * {@code Last-Modified} header.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class TheOatmealDownloaderStrategy extends AbstractIndexedDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "theoatmeal";
    static final String BASE_URL = "https://theoatmeal.com";
    static final String COMICS_FILENAME = "theoatmeal-comics.json";
    private static final String AVATAR_URL = "https://s3.amazonaws.com/theoatmeal-img/favicons/apple-icon-180x180.png";
    private static final String COMIC_PATH = "/comics/";
    private static final String LIST_PATH = "/c2index/page:";

    private final ZoneId zone;
    @ToString.Exclude
    private final Gson gson;
    @ToString.Exclude
    private final JsonStateFile<String[]> comicsFile;

    /**
     * Creates a new downloader strategy for The Oatmeal.
     */
    public TheOatmealDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            Clock clock,
            CacheProperties cacheProperties,
            @Qualifier("gsonWithLocalDate") Gson gson) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService, clock);
        this.zone = clock.getZone();
        this.gson = gson;
        this.comicsFile = new JsonStateFile<>(NfsFileOperations.resolvePath(cacheProperties.getLocation(), COMICS_FILENAME), json -> gson.fromJson(json, String[].class));
    }

    /**
     * {@inheritDoc}
     * Comics put on the site together carry the same date.
     */
    @Override
    public boolean movesTakenDates() {
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean publishesIrregularly() {
        return true;
    }

    /**
     * {@inheritDoc}
     * It costs one page, where downloading the newest comic again can cost fifty images.
     */
    @Override
    public Optional<Integer> latestStripNumber() {
        try {
            throttleService.await(SOURCE_IDENTIFIER);
            return Optional.of(newest().number());
        } catch (IOException | IllegalStateException e) {
            // The download that follows meets the same problem and reports it
            log.debug("Couldn't read the newest comic of The Oatmeal: {}", e.toString());
            return Optional.empty();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected IndexedStripData fetchLatestStrip(Comic comic) throws Exception {
        NumberedComic newest = newest();
        return fetchComic(newest.name(), newest.number());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected IndexedStripData fetchStrip(Comic comic, int stripNumber) throws Exception {
        List<String> comics = knownComics();
        if (comics.isEmpty()) {
            newest();
            comics = knownComics();
        }
        if (stripNumber < 1 || stripNumber > comics.size()) {
            throw new StripUnavailableException("The site lists comics 1 to " + comics.size() + ", not " + stripNumber);
        }
        return fetchComic(comics.get(stripNumber - 1), stripNumber);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading The Oatmeal avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    /**
     * GETs a page of the site. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }

    private record NumberedComic(String name, int number) {
    }

    private IndexedStripData fetchComic(String name, int number) throws IOException, StripUnavailableException {
        String pageUrl = BASE_URL + COMIC_PATH + name;
        List<Element> images = fetchPage(pageUrl).select("img[src*=/theoatmeal-img/comics/]");
        if (images.isEmpty()) {
            throw new StripUnavailableException("No comic images on " + pageUrl);
        }

        FetchedImage first = downloadImage(imageUrl(images.getFirst()));
        // Never fall back to today's date: it would file an old comic under the day it was fetched
        Instant posted = first.lastModified()
                .orElseThrow(() -> new IllegalStateException("No Last-Modified header to date " + pageUrl));
        List<StripImageData> extraImages = new ArrayList<>();
        for (Element image : images.subList(1, images.size())) {
            extraImages.add(new StripImageData(downloadImageData(imageUrl(image)), image.attr("alt")));
        }
        log.debug("Downloaded {} images of {}", images.size(), pageUrl);
        return new IndexedStripData(first.data(), LocalDate.ofInstant(posted, zone), number, new StripText(null, images.getFirst().attr("alt")), extraImages);
    }

    private static String imageUrl(Element image) {
        return image.absUrl("src").replace(" ", "%20");
    }

    /**
     * The comic at the top of the site's list, after numbering those that are new. Reads the list only as far back as the first page with a comic
     * already numbered, so all of it the first time.
     */
    private synchronized NumberedComic newest() throws IOException {
        List<String> known = new ArrayList<>(knownComics());
        Set<String> listed = new LinkedHashSet<>();
        String newest = null;
        int page = 1;
        boolean more = true;
        while (more) {
            Document list = fetchPage(BASE_URL + LIST_PATH + page);
            List<String> names = comicsOn(list);
            if (names.isEmpty()) {
                throw new IllegalStateException("No comics listed on page " + page + " of The Oatmeal");
            }
            newest = Optional.ofNullable(newest).orElse(names.getFirst());
            listed.addAll(names);
            page++;
            more = Collections.disjoint(known, names) && list.selectFirst("a[href$=" + LIST_PATH + page + "]") != null;
            if (more) {
                throttleService.await(SOURCE_IDENTIFIER);
            }
        }

        List<String> added = new ArrayList<>(listed);
        added.removeAll(known);
        if (!added.isEmpty()) {
            known.addAll(added.reversed());
            comicsFile.write(gson.toJson(known));
            log.info("Numbered {} new comics of The Oatmeal, {} in all", added.size(), known.size());
        }
        return new NumberedComic(newest, known.indexOf(newest) + 1);
    }

    /** The names of the comics numbered so far, in order. */
    private List<String> knownComics() throws IOException {
        return comicsFile.read().map(List::of).orElse(List.of());
    }

    /** The comics a page of the list names, newest first. */
    private static List<String> comicsOn(Document list) {
        return list.select("a[href^=" + COMIC_PATH + "], a[href^=" + BASE_URL + COMIC_PATH + "]").stream()
                .map(link -> link.attr("href").substring(link.attr("href").indexOf(COMIC_PATH) + COMIC_PATH.length()))
                .filter(name -> name.matches("[\\w-]+"))
                .distinct()
                .toList();
    }
}
