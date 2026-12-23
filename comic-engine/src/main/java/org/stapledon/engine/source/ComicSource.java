package org.stapledon.engine.source;

import java.time.DayOfWeek;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.downloader.ComicDownloaderStrategy;
import org.stapledon.engine.downloader.IndexedComicDownloaderStrategy;

/**
 * Everything ComicCacher knows about one place comics come from. Each source is one bean implementing this interface; {@link SourceRegistry}
 * collects them, registers their downloaders, and is the one list of sources the rest of the app uses (job parameters, validation, the Sources page).
 * <p>
 * Adding a source means writing its downloader strategy and one {@code ComicSource}. The catalog, start-date detection and details are optional.
 */
public interface ComicSource {

    /** What a source identifier (a comic's slug at its source) may look like. */
    Pattern IDENTIFIER_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,99}$");

    /** The id comics use in their {@code source} field, e.g. "gocomics". */
    String id();

    /** The name shown to people, e.g. "GoComics". */
    String displayName();

    /** The downloader for this source's strips and avatars. */
    ComicDownloaderStrategy downloader();

    /** True when comics from this source are numbered strips rather than dated ones. */
    default boolean indexed() {
        return downloader() instanceof IndexedComicDownloaderStrategy;
    }

    /**
     * The identifier the downloader uses for {@code comic}: its {@code sourceIdentifier}, or the fallback the downloader derives from its name. Used to
     * match configured comics to catalog entries.
     */
    String identifierFor(Comic comic);

    /** The comics in {@code comics} that come from this source. */
    default List<Comic> comicsIn(List<Comic> comics) {
        return comics.stream().filter(comic -> id().equals(comic.getSource())).toList();
    }

    /** The comics in {@code comics} that come from this source, by {@link #identifierFor identifier}. The first one wins when two share an identifier. */
    default Map<String, Comic> comicsByIdentifier(List<Comic> comics) {
        Map<String, Comic> byIdentifier = new HashMap<>();
        comicsIn(comics).forEach(comic -> byIdentifier.putIfAbsent(identifierFor(comic), comic));
        return byIdentifier;
    }

    /** A link to the comic's page at the source, for people. */
    String comicPageUrl(String identifier);

    /** Hosts that thumbnails and avatars may be downloaded from. Nothing else is fetched from a scraped URL. */
    Set<String> imageHosts();

    /** The days this source's comics publish when it has one known schedule; empty means daily. */
    default List<DayOfWeek> publicationDays() {
        return List.of();
    }

    /** Lists every comic the source offers, when it publishes such a list. */
    default Optional<SourceCatalog> catalog() {
        return Optional.empty();
    }

    /** Where every comic of this source starts, when that is fixed and needs no request. */
    default Optional<StartInfo> knownStart() {
        return Optional.empty();
    }

    /** Reads a comic's first strip (date or number) from the source, when it can. */
    default Optional<StartDetector> startDetector() {
        return Optional.empty();
    }

    /** Reads a comic's description and tags from its own page, for sources whose catalog doesn't carry them. */
    default Optional<DetailsFetcher> detailsFetcher() {
        return Optional.empty();
    }

    /** How this source's comics are backfilled, unless their full archive is wanted. */
    default BackfillMode backfillMode() {
        return BackfillMode.HISTORY;
    }

    /** True when this source can serve a comic's strips all the way back to its first, at a pace that finishes. */
    default boolean archiveAvailable() {
        return false;
    }

    /** True when {@code identifier} is a well-formed source identifier. */
    static boolean isValidIdentifier(String identifier) {
        return identifier != null && IDENTIFIER_PATTERN.matcher(identifier).matches();
    }
}
