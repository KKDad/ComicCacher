package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

import org.stapledon.engine.downloader.PennyArcadeDownloaderStrategy;

/**
 * Penny Arcade, a single comic published three days a week.
 */
@Component
public class PennyArcadeSource extends SingleComicSource {

    public PennyArcadeSource(PennyArcadeDownloaderStrategy downloader) {
        super(downloader, PennyArcadeDownloaderStrategy.SOURCE_IDENTIFIER, "Penny Arcade", "Mike Krahulik and Jerry Holkins", "https://www.penny-arcade.com/comic",
                StartInfo.ofDate(LocalDate.of(1998, 11, 18)));
    }

    @Override
    public List<DayOfWeek> publicationDays() {
        return List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);
    }
}
