package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Schlock Mercenary (schlockmercenary.com), a daily comic that ended in 2020. It is downloaded as a numbered
 * comic: it never missed a day, so strip {@code n} is the {@code n}th day of the run, and a run that has ended needs no date window. Some days are
 * several images, which are stacked into one.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class SchlockMercenaryDownloaderStrategy extends AbstractIndexedDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "schlockmercenary";
    static final String BASE_URL = "https://www.schlockmercenary.com";
    static final LocalDate FIRST_DAY = LocalDate.of(2000, 6, 12);
    /** The story's last day. Later dates hold guest art and covers. */
    static final LocalDate LAST_DAY = LocalDate.of(2020, 7, 24);
    static final int LAST_STRIP = (int) ChronoUnit.DAYS.between(FIRST_DAY, LAST_DAY) + 1;

    /**
     * Creates a new Schlock Mercenary downloader strategy.
     */
    public SchlockMercenaryDownloaderStrategy(InspectorService webInspector,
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
            throw new StripUnavailableException("The run has strips 1 to " + LAST_STRIP + ", not " + stripNumber);
        }
        LocalDate date = FIRST_DAY.plusDays(stripNumber - 1L);
        Document page = fetchPage(BASE_URL + "/" + date);
        // The block is named for its date, so another day's strip is never taken for this one
        List<Element> images = page.select(".strip-image-wrapper#strip-" + date + " img");
        if (images.isEmpty()) {
            throw new StripUnavailableException("No strip for " + date + " on " + page.location());
        }

        List<byte[]> pieces = new ArrayList<>(images.size());
        for (Element image : images) {
            String imageUrl = image.absUrl("src").replace(" ", "%20");
            log.debug("Downloading Schlock Mercenary image from {}", imageUrl);
            pieces.add(downloadImageData(imageUrl));
        }
        return new IndexedStripData(VerticalImageStack.of(pieces), date, stripNumber, StripText.ofTranscript(transcriptOf(page)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        // The icon's file name carries a hash, so it is read from a page
        Element icon = fetchPage(BASE_URL + "/").selectFirst("link[rel=apple-touch-icon][sizes=180x180]");
        if (icon == null) {
            throw new IllegalStateException("No icon on " + BASE_URL);
        }
        log.debug("Downloading Schlock Mercenary avatar from {}", icon.absUrl("href"));
        return downloadImageData(icon.absUrl("href"));
    }

    /**
     * GETs a page of the site. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }

    /** One line per paragraph of the page's transcript; empty when it has none. */
    private static String transcriptOf(Document page) {
        return page.select(".transcript p").stream()
                .map(Element::text)
                .filter(line -> !line.isBlank())
                .collect(Collectors.joining("\n"));
    }
}
