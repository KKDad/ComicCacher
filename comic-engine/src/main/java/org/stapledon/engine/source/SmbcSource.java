package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import java.time.LocalDate;

import org.stapledon.engine.downloader.SmbcDownloaderStrategy;

/**
 * Saturday Morning Breakfast Cereal, a single daily comic.
 */
@Component
public class SmbcSource extends SingleComicSource {

    public SmbcSource(SmbcDownloaderStrategy downloader) {
        super(downloader, SmbcDownloaderStrategy.SOURCE_IDENTIFIER, "Saturday Morning Breakfast Cereal", "Zach Weinersmith", "https://www.smbc-comics.com/",
                StartInfo.ofDate(LocalDate.of(2002, 9, 5)));
    }
}
