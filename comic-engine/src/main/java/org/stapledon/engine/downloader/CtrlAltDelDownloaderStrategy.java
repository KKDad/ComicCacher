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
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.config.properties.DownloaderProperties;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Ctrl+Alt+Del (cad-comic.com). The site's archive for a month lists each strip's date, page and whether it is
 * free yet: patrons get a strip months before everyone else. Only free strips are downloaded; a locked one is reported as unavailable, and can be
 * fetched once the site frees it. A strip is filed under the date the site shows for it. A date with two free strips gets the one listed first, the
 * later of the two.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class CtrlAltDelDownloaderStrategy extends AbstractDailyDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "ctrlaltdel";
    static final String BASE_URL = "https://cad-comic.com";
    /**
     * How long the site may hold a strip back from everyone but patrons. It was up to 186 days in December 2026. The daily download doesn't ask for
     * anything newer; the backfill fetches what has been freed sooner.
     */
    private static final int RELEASE_DELAY_DAYS = 190;
    private static final String AVATAR_URL = BASE_URL + "/apple-touch-icon.png";
    private static final DateTimeFormatter SITE_DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US);
    private static final DateTimeFormatter MONTH_PARAMETER = DateTimeFormatter.ofPattern("yyyyMM");

    private final DownloaderProperties properties;
    private final Clock clock;
    private final Map<YearMonth, StripArchive<Listing>> months = new ConcurrentHashMap<>();

    /**
     * Creates a new Ctrl+Alt+Del downloader strategy.
     */
    public CtrlAltDelDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            DownloaderProperties properties,
            Clock clock) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService);
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int releaseDelayDays() {
        return RELEASE_DELAY_DAYS;
    }

    /**
     * {@inheritDoc}
     * The archive says so for a whole month at once.
     */
    @Override
    public boolean isHeldBack(LocalDate date) throws IOException {
        return listing(date).filter(strip -> strip.pageUrl().isEmpty()).isPresent();
    }

    /**
     * {@inheritDoc}
     * The site gives no alt text or transcript.
     */
    @Override
    protected DownloadedStrip fetchStrip(ComicDownloadRequest request) throws Exception {
        LocalDate date = request.getDate();
        Optional<Listing> listing = listing(date);
        if (listing.isEmpty()) {
            log.warn("The Ctrl+Alt+Del archive has no strip for {}", date);
            return null;
        }
        Optional<String> pageUrl = listing.get().pageUrl();
        if (pageUrl.isEmpty()) {
            log.warn("The Ctrl+Alt+Del strip for {} is still for patrons only", date);
            return null;
        }

        Document page = fetchPage(pageUrl.get());
        String shown = Optional.ofNullable(page.selectFirst("p.comic-main-date")).map(Element::text).orElse("");
        if (!shown.equals(date.format(SITE_DATE_FORMAT))) {
            throw new IllegalStateException("Expected the strip of " + date + " on " + pageUrl.get() + ", which shows '" + shown + "'");
        }
        Element image = page.selectFirst("img[src*=/comic-image/]");
        if (image == null) {
            throw new IllegalStateException("No strip image on " + pageUrl.get());
        }

        log.debug("Downloading Ctrl+Alt+Del image from {}", pageUrl.get());
        return DownloadedStrip.imageOnly(downloadImageData(image.absUrl("src")));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading Ctrl+Alt+Del avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    /**
     * GETs a page of the site. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).maxBodySize(0).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }

    private Optional<Listing> listing(LocalDate date) throws IOException {
        return months.computeIfAbsent(YearMonth.from(date), this::monthArchive).find(date);
    }

    private StripArchive<Listing> monthArchive(YearMonth month) {
        return new StripArchive<>("Ctrl+Alt+Del " + month, properties.rememberArchiveFor(SOURCE_IDENTIFIER), clock, () -> readMonth(month));
    }

    /**
     * The month's strips by date. A month with none is an empty list; a page without the list at all is an error.
     */
    private NavigableMap<LocalDate, Listing> readMonth(YearMonth month) throws IOException {
        throttleService.await(SOURCE_IDENTIFIER);
        String url = BASE_URL + "/comic/?comic_month=" + month.format(MONTH_PARAMETER);
        Element results = fetchPage(url).getElementById("archive_results");
        if (results == null) {
            throw new IOException("No comic list on " + url);
        }

        NavigableMap<LocalDate, Listing> strips = new TreeMap<>();
        for (Element strip : results.select(".acomic")) {
            LocalDate date = LocalDate.parse(strip.select("p.adate").text(), SITE_DATE_FORMAT);
            Listing listing = new Listing(Optional.ofNullable(strip.selectFirst(".comic-wrapper[data-lock-status=unlocked] a.comic-thumbnail-link"))
                    .map(link -> link.absUrl("href")));
            // Listed newest first. A free strip beats a locked one of the same day
            strips.merge(date, listing, (kept, next) -> kept.pageUrl().isPresent() ? kept : next);
        }
        return strips;
    }

    /**
     * A date's strip in the archive: its page, or empty while it is for patrons only.
     */
    private record Listing(Optional<String> pageUrl) {
    }
}
