package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import org.stapledon.engine.downloader.GirlsWithSlingshotsDownloaderStrategy;

/**
 * Girls with Slingshots, a single numbered comic that has ended.
 */
@Component
public class GirlsWithSlingshotsSource extends SingleComicSource {

    public GirlsWithSlingshotsSource(GirlsWithSlingshotsDownloaderStrategy downloader) {
        super(downloader, GirlsWithSlingshotsDownloaderStrategy.SOURCE_IDENTIFIER, "Girls with Slingshots", "Danielle Corsetto",
                "https://www.girlswithslingshots.com/", StartInfo.ofStripNumber(1));
    }
}
