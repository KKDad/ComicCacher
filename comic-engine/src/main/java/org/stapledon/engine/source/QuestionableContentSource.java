package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import org.stapledon.engine.downloader.QuestionableContentDownloaderStrategy;

/**
 * Questionable Content, a single numbered comic.
 */
@Component
public class QuestionableContentSource extends SingleComicSource {

    /** Strips #1-78 were uploaded together and all carry one date, so #79 is the first that can be filed under its own day. */
    private static final int FIRST_DATED_STRIP = 79;

    public QuestionableContentSource(QuestionableContentDownloaderStrategy downloader) {
        super(downloader, QuestionableContentDownloaderStrategy.SOURCE_IDENTIFIER, "Questionable Content", "Jeph Jacques", "https://www.questionablecontent.net/",
                StartInfo.ofStripNumber(FIRST_DATED_STRIP));
    }
}
