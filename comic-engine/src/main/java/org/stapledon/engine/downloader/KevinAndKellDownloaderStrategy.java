package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Kevin and Kell (kevinandkell.com). A strip's image URL follows from its date, so no page is read: one request
 * per strip. A date with no strip answers HTTP 404, which the base class reports as unavailable.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class KevinAndKellDownloaderStrategy extends AbstractDailyDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "kevinandkell";
    static final String BASE_URL = "https://www.kevinandkell.com";
    /** The site has no larger square art than its 32x32 icon. */
    private static final String AVATAR_URL = BASE_URL + "/images/favicon.png";
    private static final DateTimeFormatter FILE_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

    /**
     * Creates a new Kevin and Kell downloader strategy.
     */
    public KevinAndKellDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService);
    }

    /**
     * {@inheritDoc}
     * The site gives no alt text or transcript.
     */
    @Override
    protected DownloadedStrip downloadStrip(ComicDownloadRequest request) throws Exception {
        String url = stripImageUrl(request.getDate());
        log.debug("Downloading Kevin and Kell image from {}", url);
        return DownloadedStrip.imageOnly(downloadImageData(url));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading Kevin and Kell avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    private static String stripImageUrl(LocalDate date) {
        return String.format("%s/%d/strips/kk%s.jpg", BASE_URL, date.getYear(), date.format(FILE_DATE_FORMAT));
    }
}
