package org.stapledon.engine.downloader;

import lombok.ToString;
import org.springframework.stereotype.Component;

import java.net.HttpURLConnection;
import java.time.Clock;

import org.stapledon.common.config.properties.DownloaderProperties;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Saturday Morning Breakfast Cereal (smbc-comics.com). Older strips are at their date and newer ones at a title,
 * so only the archive says where a date's strip is.
 */
@ToString(callSuper = true)
@Component
public class SmbcDownloaderStrategy extends AbstractComicControlDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "smbc";
    static final String BASE_URL = "https://www.smbc-comics.com";

    /**
     * Creates a new SMBC downloader strategy.
     */
    public SmbcDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            DownloaderProperties properties,
            Clock clock) {
        super(SOURCE_IDENTIFIER, "SMBC", BASE_URL, BASE_URL + "/images/moblogo.webp", webInspector, imageValidationService, userAgentService, throttleService, properties, clock);
    }

    /**
     * {@inheritDoc}
     * The site answers its archive page with HTTP 500 and the whole list all the same.
     */
    @Override
    boolean archiveStatusIsUsable(int status) {
        return status == HttpURLConnection.HTTP_INTERNAL_ERROR || super.archiveStatusIsUsable(status);
    }
}
