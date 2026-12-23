package org.stapledon.engine.source;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.downloader.ComicDownloaderStrategy;

/**
 * Base for a source that is the site of one comic. Its catalog is that one comic, and its first strip is known; neither needs a request. The source's
 * id is also the comic's identifier. A comic with a known schedule overrides {@link #publicationDays()}.
 */
abstract class SingleComicSource implements ComicSource {

    private final ComicDownloaderStrategy downloader;
    private final String siteUrl;
    private final SourceCatalogEntry comic;
    private final StartInfo firstStrip;

    protected SingleComicSource(ComicDownloaderStrategy downloader, String id, String name, String author, String siteUrl, StartInfo firstStrip) {
        this.downloader = downloader;
        this.siteUrl = siteUrl;
        this.comic = new SourceCatalogEntry(id, name, author, null, firstStrip.date());
        this.firstStrip = firstStrip;
    }

    @Override
    public String id() {
        return comic.identifier();
    }

    @Override
    public String displayName() {
        return comic.name();
    }

    @Override
    public ComicDownloaderStrategy downloader() {
        return downloader;
    }

    @Override
    public String identifierFor(Comic configured) {
        return comic.identifier();
    }

    @Override
    public String comicPageUrl(String identifier) {
        return siteUrl;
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
                return siteUrl;
            }

            @Override
            public boolean isBuiltIn() {
                return true;
            }

            @Override
            public List<SourceCatalogEntry> fetch() {
                return List.of(comic);
            }
        });
    }

    @Override
    public Optional<StartInfo> knownStart() {
        return Optional.of(firstStrip);
    }

    @Override
    public Optional<StartDetector> startDetector() {
        return Optional.of(_ -> knownStart());
    }

    /** One comic's archive is small enough to fetch whole. */
    @Override
    public boolean archiveAvailable() {
        return true;
    }
}
