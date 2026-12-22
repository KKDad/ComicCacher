package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.engine.downloader.ComicDownloaderStrategy;
import org.stapledon.engine.downloader.QuestionableContentDownloaderStrategy;

/**
 * Questionable Content, a single numbered comic. Its catalog is that one comic, and its first strip is known; neither needs a request.
 */
@Component
public class QuestionableContentSource implements ComicSource {

    static final String ID = QuestionableContentDownloaderStrategy.SOURCE_IDENTIFIER;
    /** Strips #1-78 were uploaded together and all carry one date, so #79 is the first that can be filed under its own day. */
    static final int FIRST_DATED_STRIP = 79;
    private static final String IDENTIFIER = "questionablecontent";
    private static final String NAME = "Questionable Content";
    private static final String SITE_URL = "https://www.questionablecontent.net/";

    private final QuestionableContentDownloaderStrategy downloader;

    public QuestionableContentSource(QuestionableContentDownloaderStrategy downloader) {
        this.downloader = downloader;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return NAME;
    }

    @Override
    public ComicDownloaderStrategy downloader() {
        return downloader;
    }

    @Override
    public String identifierFor(ComicItem comic) {
        return IDENTIFIER;
    }

    @Override
    public String comicPageUrl(String identifier) {
        return SITE_URL;
    }

    @Override
    public Set<String> imageHosts() {
        return Set.of();
    }

    @Override
    public Optional<SourceCatalog> catalog() {
        return Optional.of(new SourceCatalog() {
            @Override
            public String catalogUrl() {
                return SITE_URL;
            }

            @Override
            public List<SourceCatalogEntry> fetch() {
                return List.of(new SourceCatalogEntry(IDENTIFIER, NAME, "Jeph Jacques", null, null));
            }
        });
    }

    @Override
    public Optional<StartDetector> startDetector() {
        return Optional.of(_ -> Optional.of(StartInfo.ofStripNumber(FIRST_DATED_STRIP)));
    }
}
