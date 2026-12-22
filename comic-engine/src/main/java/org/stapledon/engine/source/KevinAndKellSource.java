package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import java.time.LocalDate;

import org.stapledon.engine.downloader.KevinAndKellDownloaderStrategy;

/**
 * Kevin and Kell, a single daily comic.
 */
@Component
public class KevinAndKellSource extends SingleComicSource {

    public KevinAndKellSource(KevinAndKellDownloaderStrategy downloader) {
        super(downloader, KevinAndKellDownloaderStrategy.SOURCE_IDENTIFIER, "Kevin and Kell", "Bill Holbrook", "https://www.kevinandkell.com/",
                StartInfo.ofDate(LocalDate.of(1995, 9, 3)));
    }
}
