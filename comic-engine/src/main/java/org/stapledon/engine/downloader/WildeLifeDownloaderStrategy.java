package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.NavigableMap;

import org.stapledon.common.config.properties.DownloaderProperties;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Wilde Life (wildelifecomic.com). The comic has changed the days it publishes on several times, so it is
 * downloaded as a numbered comic: strip {@code n} is the {@code n}th date in the site's archive. Only one strip is stored per date, so the archive's
 * other pages of that date have no number. A date the site adds or removes in the past shifts the numbers after it.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class WildeLifeDownloaderStrategy extends AbstractIndexedDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "wildelife";
    static final String BASE_URL = "https://www.wildelifecomic.com";
    static final String ARCHIVE_URL = BASE_URL + "/comic/archive";
    private static final String AVATAR_URL = BASE_URL + "/images/logo.png";

    private final Clock clock;
    private final StripArchive<String> archive;

    /**
     * Creates a new Wilde Life downloader strategy.
     */
    public WildeLifeDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            DownloaderProperties properties,
            Clock clock) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService, clock);
        this.clock = clock;
        this.archive = new StripArchive<>("Wilde Life", properties.rememberArchiveFor(SOURCE_IDENTIFIER), clock, this::readArchive);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected IndexedStripData fetchLatestStrip(ComicItem comic) throws Exception {
        // Asking up to today reads the archive again unless today's strip is already listed
        NavigableMap<LocalDate, String> pages = archive.entries(LocalDate.now(clock));
        return readStrip(pages, pages.size());
    }

    /**
     * {@inheritDoc}
     * The image's title is the strip's hover text; there is no transcript.
     */
    @Override
    protected IndexedStripData fetchStrip(ComicItem comic, int stripNumber) throws Exception {
        // Any remembered archive that is not too old will do for an earlier strip
        return readStrip(archive.entries(LocalDate.MIN), stripNumber);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading Wilde Life avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    /**
     * GETs a page of the site. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        // No size limit: the archive grows with every strip, and Jsoup would silently cut it off
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).maxBodySize(0).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }

    private IndexedStripData readStrip(NavigableMap<LocalDate, String> pages, int stripNumber) throws Exception {
        if (stripNumber < 1 || stripNumber > pages.size()) {
            throw new StripUnavailableException("The archive has strips 1 to " + pages.size() + ", not " + stripNumber);
        }
        Map.Entry<LocalDate, String> listed = pages.entrySet().stream().skip(stripNumber - 1L).findFirst().orElseThrow();
        String pageUrl = listed.getValue();

        ComicControlPages.Strip strip = ComicControlPages.strip(fetchListedPage(pageUrl))
                .orElseThrow(() -> new IllegalStateException("No dated strip image on " + pageUrl));
        // A strip that has moved since the archive was read must not be stored under another date's number
        if (!strip.posted().equals(listed.getKey())) {
            archive.forget(pageUrl + " is dated " + strip.posted() + ", not " + listed.getKey());
            throw new StripUnavailableException(pageUrl + " is dated " + strip.posted() + ", not " + listed.getKey());
        }

        log.debug("Downloading Wilde Life image from {}", strip.imageUrl());
        return new IndexedStripData(downloadImageData(strip.imageUrl()), strip.posted(), stripNumber, new StripText(null, strip.altText()));
    }

    private Document fetchListedPage(String url) throws IOException {
        try {
            return fetchPage(url);
        } catch (HttpStatusException e) {
            if (e.getStatusCode() == HttpURLConnection.HTTP_NOT_FOUND) {
                archive.forget("a page it lists is gone: " + url);
            }
            throw e;
        }
    }

    /**
     * The archive's strip pages by date.
     */
    private NavigableMap<LocalDate, String> readArchive() throws IOException {
        return ComicControlPages.stripPages(fetchPage(ARCHIVE_URL), BASE_URL);
    }
}
