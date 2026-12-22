package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Connection;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.stapledon.common.config.properties.DownloaderProperties;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Saturday Morning Breakfast Cereal (smbc-comics.com). Older strips are at their date and newer ones at a title,
 * so the archive page, which lists every strip's date and page, says where a date's strip is. The strip's page is then checked to carry that date. A
 * date with two strips gets the later one.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class SmbcDownloaderStrategy extends AbstractDailyDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "smbc";
    static final String BASE_URL = "https://www.smbc-comics.com";
    static final String ARCHIVE_URL = BASE_URL + "/comic/archive";
    private static final String AVATAR_URL = BASE_URL + "/images/moblogo.webp";
    private static final DateTimeFormatter SITE_DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US);
    private static final Pattern SITE_DATE = Pattern.compile("([A-Z][a-z]+ \\d{1,2}, \\d{4})");

    private final StripArchive<String> archive;

    /**
     * Creates a new SMBC downloader strategy.
     */
    public SmbcDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            DownloaderProperties properties,
            Clock clock) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService);
        this.archive = new StripArchive<>("SMBC", properties.rememberArchiveFor(SOURCE_IDENTIFIER), clock, this::readArchive);
    }

    /**
     * {@inheritDoc}
     * The image's title is the strip's hover text; there is no transcript.
     */
    @Override
    protected DownloadedStrip downloadStrip(ComicDownloadRequest request) throws Exception {
        Optional<String> pageUrl = archive.find(request.getDate());
        if (pageUrl.isEmpty()) {
            log.warn("The SMBC archive has no strip for {}", request.getDate());
            return null;
        }

        Document page = fetchListedPage(pageUrl.get());
        Optional<LocalDate> posted = Optional.ofNullable(page.selectFirst(".cc-publishtime")).flatMap(time -> siteDate(time.text()));
        Element image = page.selectFirst("img#cc-comic");
        if (posted.isEmpty() || image == null) {
            throw new IllegalStateException("No dated strip image on " + pageUrl.get());
        }
        // A strip that has moved since the archive was read must not be stored under this date
        if (!posted.get().equals(request.getDate())) {
            archive.forget(pageUrl.get() + " is dated " + posted.get() + ", not " + request.getDate());
            log.warn("No SMBC strip for {}: {} is dated {}", request.getDate(), pageUrl.get(), posted.get());
            return null;
        }

        // Some old file names hold spaces
        String imageUrl = image.absUrl("src").replace(" ", "%20");
        log.debug("Downloading SMBC image from {}", imageUrl);
        return new DownloadedStrip(downloadImageData(imageUrl), new StripText(null, image.attr("title")));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading SMBC avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    /**
     * GETs a page of the site. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }

    /**
     * GETs the archive page. The site answers it with HTTP 500 and the whole list all the same, so that status is accepted; every other error is thrown.
     */
    Document fetchArchivePage(String url) throws IOException {
        // No size limit: the list grows with every strip, and Jsoup would silently cut it off
        Connection.Response response = Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).timeout(DownloaderConstants.DEFAULT_TIMEOUT)
                .ignoreHttpErrors(true).maxBodySize(0).execute();
        int status = response.statusCode();
        log.debug("GET {} [{}] -> HTTP {}", url, SOURCE_IDENTIFIER, status);
        if (status != HttpURLConnection.HTTP_OK && status != HttpURLConnection.HTTP_INTERNAL_ERROR) {
            throw new HttpStatusException("HTTP error fetching URL", status, url);
        }
        return response.parse();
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
        NavigableMap<LocalDate, String> pages = new TreeMap<>();
        // Listed oldest first, so a later strip of the same day replaces an earlier one
        for (Element option : fetchArchivePage(ARCHIVE_URL).select("option[value^=comic/]")) {
            siteDate(option.text()).ifPresent(date -> pages.put(date, BASE_URL + "/" + option.attr("value")));
        }
        return pages;
    }

    /**
     * The first date written the site's way ("December 21, 2026") in {@code text}.
     */
    private static Optional<LocalDate> siteDate(String text) {
        Matcher date = SITE_DATE.matcher(text);
        return date.find() ? Optional.of(LocalDate.parse(date.group(1), SITE_DATE_FORMAT)) : Optional.empty();
    }
}
