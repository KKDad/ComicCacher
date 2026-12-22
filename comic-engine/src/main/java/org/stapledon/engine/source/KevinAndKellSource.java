package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.engine.downloader.ComicDownloaderStrategy;
import org.stapledon.engine.downloader.KevinAndKellDownloaderStrategy;

/**
 * Kevin and Kell, a single daily comic. Its catalog is that one comic, and its first strip is known; neither needs a request.
 */
@Component
public class KevinAndKellSource implements ComicSource {

    static final String ID = KevinAndKellDownloaderStrategy.SOURCE_IDENTIFIER;
    static final LocalDate FIRST_STRIP = LocalDate.of(1995, 9, 3);
    private static final String IDENTIFIER = "kevinandkell";
    private static final String NAME = "Kevin and Kell";
    private static final String SITE_URL = "https://www.kevinandkell.com/";

    private final KevinAndKellDownloaderStrategy downloader;

    public KevinAndKellSource(KevinAndKellDownloaderStrategy downloader) {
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
                return List.of(new SourceCatalogEntry(IDENTIFIER, NAME, "Bill Holbrook", null, FIRST_STRIP));
            }
        });
    }

    @Override
    public Optional<StartDetector> startDetector() {
        return Optional.of(_ -> Optional.of(StartInfo.ofDate(FIRST_STRIP)));
    }
}
