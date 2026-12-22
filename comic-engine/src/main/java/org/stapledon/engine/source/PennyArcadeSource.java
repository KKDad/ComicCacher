package org.stapledon.engine.source;

import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.engine.downloader.ComicDownloaderStrategy;
import org.stapledon.engine.downloader.PennyArcadeDownloaderStrategy;

/**
 * Penny Arcade, a single comic published three days a week. Its catalog is that one comic, and its first strip is known; neither needs a request.
 */
@Component
public class PennyArcadeSource implements ComicSource {

    static final String ID = PennyArcadeDownloaderStrategy.SOURCE_IDENTIFIER;
    static final LocalDate FIRST_STRIP = LocalDate.of(1998, 11, 18);
    private static final String IDENTIFIER = "pennyarcade";
    private static final String NAME = "Penny Arcade";
    private static final String SITE_URL = "https://www.penny-arcade.com/comic";

    private final PennyArcadeDownloaderStrategy downloader;

    public PennyArcadeSource(PennyArcadeDownloaderStrategy downloader) {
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
    public List<DayOfWeek> publicationDays() {
        return List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);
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
                return List.of(new SourceCatalogEntry(IDENTIFIER, NAME, "Mike Krahulik and Jerry Holkins", null, FIRST_STRIP));
            }
        });
    }

    @Override
    public Optional<StartDetector> startDetector() {
        return Optional.of(_ -> Optional.of(StartInfo.ofDate(FIRST_STRIP)));
    }
}
