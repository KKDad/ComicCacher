package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Penny Arcade (penny-arcade.com). A date's URL redirects to that strip's page, whose {@code og:image} is the
 * whole strip (the page itself shows single panels). A date with no strip answers HTTP 404, which the base class reports as unavailable.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class PennyArcadeDownloaderStrategy extends AbstractDailyDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "pennyarcade";
    static final String BASE_URL = "https://www.penny-arcade.com";
    /** The site's own icon is only 16x16. */
    private static final String AVATAR_URL = "https://assets.penny-arcade.com/img/avatars/avatar-tycho-nervous@2x.jpg";
    private static final DateTimeFormatter PATH_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    /**
     * Creates a new Penny Arcade downloader strategy.
     */
    public PennyArcadeDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService);
    }

    /**
     * {@inheritDoc}
     * The page gives no alt text or transcript.
     */
    @Override
    protected DownloadedStrip downloadStrip(ComicDownloadRequest request) throws Exception {
        String dateUrl = BASE_URL + "/comic/" + request.getDate().format(PATH_DATE_FORMAT);
        Document page = fetchPage(dateUrl);
        // A redirect anywhere else (such as the latest strip) must not be stored under this date
        if (!page.location().startsWith(dateUrl + "/")) {
            log.warn("No Penny Arcade strip for {}: {} led to {}", request.getDate(), dateUrl, page.location());
            return null;
        }

        // Pages without a strip name the site logo here
        Optional<String> imageUrl = Optional.ofNullable(page.selectFirst("meta[property=og:image]"))
                .map(meta -> meta.attr("content"))
                .filter(url -> url.contains("/comics/"));
        if (imageUrl.isEmpty()) {
            log.warn("No Penny Arcade strip image on {}", page.location());
            return null;
        }

        log.debug("Downloading Penny Arcade image from {}", imageUrl.get());
        return DownloadedStrip.imageOnly(downloadImageData(imageUrl.get()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading Penny Arcade avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    /**
     * GETs a page of the site, following redirects. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }
}
