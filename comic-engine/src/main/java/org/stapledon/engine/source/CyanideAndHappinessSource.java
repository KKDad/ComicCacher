package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import java.time.LocalDate;

import org.stapledon.engine.downloader.CyanideAndHappinessDownloaderStrategy;

/**
 * Cyanide &amp; Happiness, a single daily comic.
 */
@Component
public class CyanideAndHappinessSource extends SingleComicSource {

    public CyanideAndHappinessSource(CyanideAndHappinessDownloaderStrategy downloader) {
        super(downloader, CyanideAndHappinessDownloaderStrategy.SOURCE_IDENTIFIER, "Cyanide & Happiness", "Explosm", "https://explosm.net/comics/latest",
                StartInfo.ofDate(LocalDate.of(2005, 1, 26)));
    }
}
