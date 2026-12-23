package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Questionable Content (questionablecontent.net). Strips are numbered. Each strip's page names its image
 * ({@code img#strip}; the extension varies), and as no page carries a date, the strip is dated by the image's {@code Last-Modified} header.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class QuestionableContentDownloaderStrategy extends AbstractIndexedDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "questionablecontent";
    static final String BASE_URL = "https://www.questionablecontent.net";
    private static final String AVATAR_URL = BASE_URL + "/favicon/apple-icon-180x180.png";
    private static final Pattern STRIP_FILE = Pattern.compile("/comics/(\\d+)\\.\\w+$");

    private final ZoneId zone;

    /**
     * Creates a new Questionable Content downloader strategy.
     */
    public QuestionableContentDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            Clock clock) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService, clock);
        this.zone = clock.getZone();
    }

    /**
     * {@inheritDoc}
     * A strip is dated by when its image was uploaded, and several can be uploaded on one day.
     */
    @Override
    public boolean movesTakenDates() {
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected IndexedStripData fetchLatestStrip(Comic comic) throws Exception {
        return fetchStripFromPage(BASE_URL + "/");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected IndexedStripData fetchStrip(Comic comic, int stripNumber) throws Exception {
        return fetchStripFromPage(BASE_URL + "/view.php?comic=" + stripNumber);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading Questionable Content avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    /**
     * GETs a page of the site. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }

    private IndexedStripData fetchStripFromPage(String pageUrl) throws IOException, StripUnavailableException {
        Element img = fetchPage(pageUrl).selectFirst("img#strip");
        if (img == null) {
            throw new IllegalStateException("No strip image on " + pageUrl);
        }
        String imageUrl = img.absUrl("src");
        Matcher file = STRIP_FILE.matcher(imageUrl);
        if (!file.find()) {
            throw new StripUnavailableException("The image on " + pageUrl + " is not a numbered strip: " + img.attr("src"));
        }

        log.debug("Downloading Questionable Content image from {}", imageUrl);
        FetchedImage image = downloadImage(imageUrl);
        // Never fall back to today's date: it would file an archive strip under the day it was fetched
        Instant posted = image.lastModified()
                .orElseThrow(() -> new IllegalStateException("No Last-Modified header to date " + imageUrl));
        return new IndexedStripData(image.data(), LocalDate.ofInstant(posted, zone), Integer.parseInt(file.group(1)), StripText.NONE);
    }
}
