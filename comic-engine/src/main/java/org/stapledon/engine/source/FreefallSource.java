package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import org.stapledon.engine.downloader.FreefallDownloaderStrategy;

/**
 * Freefall, a single numbered comic that starts at strip 1.
 */
@Component
public class FreefallSource extends SingleComicSource {

    public FreefallSource(FreefallDownloaderStrategy downloader) {
        super(downloader, FreefallDownloaderStrategy.SOURCE_IDENTIFIER, "Freefall", "Mark Stanley", "https://freefall.purrsia.com/",
                StartInfo.ofStripNumber(1));
    }
}
