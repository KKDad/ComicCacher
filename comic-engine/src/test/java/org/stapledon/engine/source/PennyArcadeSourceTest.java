package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.engine.downloader.PennyArcadeDownloaderStrategy;

@ExtendWith(MockitoExtension.class)
class PennyArcadeSourceTest {

    private static final LocalDate FIRST_STRIP = LocalDate.of(1998, 11, 18);

    @Mock
    private PennyArcadeDownloaderStrategy downloader;

    @Test
    void listsOneDailyComicWithItsFirstStripAndPublicationDays() throws IOException {
        PennyArcadeSource source = new PennyArcadeSource(downloader);

        assertThat(source.indexed()).isFalse();
        assertThat(source.publicationDays()).containsExactly(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);
        assertThat(source.catalog().orElseThrow().fetch())
                .containsExactly(new SourceCatalogEntry("pennyarcade", "Penny Arcade", "Mike Krahulik and Jerry Holkins", null, FIRST_STRIP));
        ComicItem comic = ComicItem.builder().id(42).name("Penny Arcade").source("pennyarcade").build();
        assertThat(source.startDetector().orElseThrow().detect(comic)).contains(StartInfo.ofDate(FIRST_STRIP));
    }
}
