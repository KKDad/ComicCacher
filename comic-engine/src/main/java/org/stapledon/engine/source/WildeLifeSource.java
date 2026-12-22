package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import org.stapledon.engine.downloader.WildeLifeDownloaderStrategy;

/**
 * Wilde Life, a single comic numbered by the dates in its archive.
 */
@Component
public class WildeLifeSource extends SingleComicSource {

    public WildeLifeSource(WildeLifeDownloaderStrategy downloader) {
        super(downloader, WildeLifeDownloaderStrategy.SOURCE_IDENTIFIER, "Wilde Life", "Pascalle Lepas", "https://www.wildelifecomic.com/",
                StartInfo.ofStripNumber(1));
    }
}
