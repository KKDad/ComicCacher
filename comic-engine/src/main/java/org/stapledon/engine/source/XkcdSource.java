package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import org.stapledon.engine.downloader.XkcdDownloaderStrategy;

/**
 * xkcd, a single numbered comic that starts at strip 1.
 */
@Component
public class XkcdSource extends SingleComicSource {

    public XkcdSource(XkcdDownloaderStrategy downloader) {
        super(downloader, XkcdDownloaderStrategy.SOURCE_IDENTIFIER, "xkcd", "Randall Munroe", "https://xkcd.com/",
                StartInfo.ofStripNumber(1));
    }
}
