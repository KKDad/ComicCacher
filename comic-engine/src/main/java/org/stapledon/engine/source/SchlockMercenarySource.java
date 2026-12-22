package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import org.stapledon.engine.downloader.SchlockMercenaryDownloaderStrategy;

/**
 * Schlock Mercenary, a single comic that has ended, numbered by the day of its run.
 */
@Component
public class SchlockMercenarySource extends SingleComicSource {

    public SchlockMercenarySource(SchlockMercenaryDownloaderStrategy downloader) {
        super(downloader, SchlockMercenaryDownloaderStrategy.SOURCE_IDENTIFIER, "Schlock Mercenary", "Howard Tayler", "https://www.schlockmercenary.com/",
                StartInfo.ofStripNumber(1));
    }
}
