package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.LocalDate;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.engine.downloader.KevinAndKellDownloaderStrategy;

@ExtendWith(MockitoExtension.class)
class KevinAndKellSourceTest {

    private static final LocalDate FIRST_STRIP = LocalDate.of(1995, 9, 3);

    @Mock
    private KevinAndKellDownloaderStrategy downloader;

    @Test
    void listsOneDailyComicWithItsFirstStrip() throws IOException {
        KevinAndKellSource source = new KevinAndKellSource(downloader);

        assertThat(source.indexed()).isFalse();
        assertThat(source.catalog().orElseThrow().fetch())
                .containsExactly(new SourceCatalogEntry("kevinandkell", "Kevin and Kell", "Bill Holbrook", null, FIRST_STRIP));
        ComicItem comic = ComicItem.builder().id(42).name("Kevin and Kell").source("kevinandkell").build();
        assertThat(source.startDetector().orElseThrow().detect(comic)).contains(StartInfo.ofDate(FIRST_STRIP));
    }
}
