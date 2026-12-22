package org.stapledon.engine.downloader;

import lombok.ToString;
import org.springframework.stereotype.Component;

import java.time.Clock;

import org.stapledon.common.config.properties.DownloaderProperties;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Wilde Life (wildelifecomic.com).
 */
@ToString(callSuper = true)
@Component
public class WildeLifeDownloaderStrategy extends AbstractComicControlDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "wildelife";
    static final String BASE_URL = "https://www.wildelifecomic.com";

    /**
     * Creates a new Wilde Life downloader strategy.
     */
    public WildeLifeDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            DownloaderProperties properties,
            Clock clock) {
        super(SOURCE_IDENTIFIER, "Wilde Life", BASE_URL, BASE_URL + "/images/logo.png", webInspector, imageValidationService, userAgentService, throttleService, properties, clock);
    }
}
