package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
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
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading the original run of Girls with Slingshots (girlswithslingshots.com), numbered strips that ended in 2015. The
 * site has since been posting them again under other addresses; those repeats are not downloaded. A strip's page is at {@code gws<n>} or
 * {@code gws-<n>}, with no rule for which, and carries the date it was first posted.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class GirlsWithSlingshotsDownloaderStrategy extends AbstractIndexedDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "girlswithslingshots";
    static final String BASE_URL = "https://www.girlswithslingshots.com";
    /** The run ended here; the next page is the first repeat. */
    static final int LAST_STRIP = 2008;
    private static final String AVATAR_URL = BASE_URL + "/templates/2023/images/logo.png";
    private static final DateTimeFormatter SITE_DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US);
    private static final Pattern SITE_DATE = Pattern.compile("([A-Z][a-z]+ \\d{1,2}, \\d{4})");
    /** Most strips are titled with their own file name, which is not hover text. */
    private static final Pattern FILE_NAME_TITLE = Pattern.compile("(?i)gws\\s*#?\\d+");

    /**
     * Creates a new Girls with Slingshots downloader strategy.
     */
    public GirlsWithSlingshotsDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            Clock clock) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService, clock);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean runEnded() {
        return true;
    }

    /**
     * {@inheritDoc}
     * Two strips were sometimes posted on one day.
     */
    @Override
    public boolean movesTakenDates() {
        return true;
    }

    /**
     * {@inheritDoc}
     * The run has ended, so this is always its last strip.
     */
    @Override
    protected IndexedStripData fetchLatestStrip(Comic comic) throws Exception {
        return fetchStrip(comic, LAST_STRIP);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected IndexedStripData fetchStrip(Comic comic, int stripNumber) throws Exception {
        if (stripNumber < 1 || stripNumber > LAST_STRIP) {
            throw new StripUnavailableException("The original run has strips 1 to " + LAST_STRIP + ", not " + stripNumber);
        }
        // An address the site doesn't use answers with an empty page, not a 404
        for (String slug : List.of("gws" + stripNumber, "gws-" + stripNumber)) {
            Optional<Document> page = fetchStripPage(BASE_URL + "/comic/" + slug);
            Element image = page.map(found -> found.selectFirst("img#cc-comic")).orElse(null);
            if (image != null) {
                return readStrip(page.get(), image, stripNumber);
            }
        }
        throw new StripUnavailableException("No page for strip #" + stripNumber);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading Girls with Slingshots avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    /**
     * GETs a page of the site. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }

    private Optional<Document> fetchStripPage(String url) throws IOException {
        try {
            return Optional.of(fetchPage(url));
        } catch (HttpStatusException e) {
            if (e.getStatusCode() == HttpURLConnection.HTTP_NOT_FOUND) {
                return Optional.empty();
            }
            throw e;
        }
    }

    private IndexedStripData readStrip(Document page, Element image, int stripNumber) throws IOException {
        // Never fall back to today's date: it would file an old strip under the day it was fetched
        LocalDate posted = Optional.ofNullable(page.selectFirst(".cc-publishtime"))
                .map(time -> SITE_DATE.matcher(time.text()))
                .filter(Matcher::find)
                .map(date -> LocalDate.parse(date.group(1), SITE_DATE_FORMAT))
                .orElseThrow(() -> new IllegalStateException("No posting date on " + page.location()));

        String title = image.attr("title").strip();
        StripText text = FILE_NAME_TITLE.matcher(title).matches() ? StripText.NONE : new StripText(null, title);

        String imageUrl = image.absUrl("src").replace(" ", "%20");
        log.debug("Downloading Girls with Slingshots image from {}", imageUrl);
        return new IndexedStripData(downloadImageData(imageUrl), posted, stripNumber, text);
    }
}
