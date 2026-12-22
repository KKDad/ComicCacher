package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

import org.stapledon.engine.downloader.CtrlAltDelDownloaderStrategy;

/**
 * Ctrl+Alt+Del, a single comic published three days a week.
 */
@Component
public class CtrlAltDelSource extends SingleComicSource {

    public CtrlAltDelSource(CtrlAltDelDownloaderStrategy downloader) {
        super(downloader, CtrlAltDelDownloaderStrategy.SOURCE_IDENTIFIER, "Ctrl+Alt+Del", "Tim Buckley", "https://cad-comic.com/comic/",
                StartInfo.ofDate(LocalDate.of(2002, 10, 23)));
    }

    @Override
    public List<DayOfWeek> publicationDays() {
        return List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);
    }
}
