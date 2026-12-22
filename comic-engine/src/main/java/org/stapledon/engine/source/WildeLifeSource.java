package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

import org.stapledon.engine.downloader.WildeLifeDownloaderStrategy;

/**
 * Wilde Life, a single comic published three days a week since 2019.
 */
@Component
public class WildeLifeSource extends SingleComicSource {

    public WildeLifeSource(WildeLifeDownloaderStrategy downloader) {
        super(downloader, WildeLifeDownloaderStrategy.SOURCE_IDENTIFIER, "Wilde Life", "Pascalle Lepas", "https://www.wildelifecomic.com/",
                StartInfo.ofDate(LocalDate.of(2014, 8, 9)));
    }

    @Override
    public List<DayOfWeek> publicationDays() {
        return List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);
    }
}
