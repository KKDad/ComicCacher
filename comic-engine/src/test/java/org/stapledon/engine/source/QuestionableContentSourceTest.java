package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.engine.downloader.QuestionableContentDownloaderStrategy;

@ExtendWith(MockitoExtension.class)
class QuestionableContentSourceTest {

    @Mock
    private QuestionableContentDownloaderStrategy downloader;

    @Test
    void listsOneNumberedComicStartingAtTheFirstDatedStrip() throws IOException {
        QuestionableContentSource source = new QuestionableContentSource(downloader);

        assertThat(source.catalog().orElseThrow().fetch())
                .containsExactly(new SourceCatalogEntry("questionablecontent", "Questionable Content", "Jeph Jacques", null, null));
        ComicItem comic = ComicItem.builder().id(42).name("Questionable Content").source("questionablecontent").build();
        assertThat(source.startDetector().orElseThrow().detect(comic)).contains(StartInfo.ofStripNumber(79));
    }
}
