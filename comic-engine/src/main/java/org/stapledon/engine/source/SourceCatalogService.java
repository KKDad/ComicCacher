package org.stapledon.engine.source;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.StartSource;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.source.ComicValidator.Problem;
import org.stapledon.engine.source.SourceCatalogState.Entry;
import org.stapledon.engine.source.SourceCatalogState.SourceEntries;

/**
 * The Sources page's view of the stored catalogs: each source's summary, its catalog entries matched to configured comics, and adding a comic from one.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SourceCatalogService {

    private final SourceRegistry sources;
    private final SourceCatalogRepository repository;
    private final ComicRecordService comics;
    private final ComicValidator validator;
    private final AvatarRequestService avatars;
    private final StartDetectionService starts;

    /**
     * A source and how its catalog and comics stand.
     */
    public record SourceSummary(ComicSource source, int configuredCount, int activeCount, int catalogCount, OffsetDateTime lastRefreshed,
            OffsetDateTime lastAttempt, String lastError) {
    }

    /**
     * Every source's summary, by display name.
     */
    public List<SourceSummary> summaries() {
        return sources.all().stream().map(this::summary).toList();
    }

    /**
     * One source's summary.
     */
    public Optional<SourceSummary> summary(String sourceId) {
        return sources.find(sourceId).map(this::summary);
    }

    private SourceSummary summary(ComicSource source) {
        List<ComicItem> configured = source.comicsIn(comics.getAllComics());
        Optional<SourceEntries> catalog = repository.find(source.id());
        int listed = catalog.map(c -> (int) c.getEntries().values().stream().filter(e -> e.getRemovedAt() == null).count()).orElse(0);
        return new SourceSummary(source, configured.size(), (int) configured.stream().filter(ComicItem::isActive).count(), listed,
                catalog.map(SourceEntries::getLastRefreshed).orElse(null),
                catalog.map(SourceEntries::getLastAttempt).orElse(null),
                catalog.map(SourceEntries::getLastError).orElse(null));
    }

    /**
     * One catalog entry, with the configured comic it matches (or null).
     */
    public record CatalogRow(String identifier, Entry entry, ComicItem comic) {
    }

    /**
     * A source's catalog by name, each entry joined to the configured comic with the same identifier.
     */
    public List<CatalogRow> catalog(String sourceId) {
        Optional<ComicSource> source = sources.find(sourceId);
        if (source.isEmpty()) {
            return List.of();
        }
        Map<String, ComicItem> byIdentifier = source.get().comicsByIdentifier(comics.getAllComics());
        return repository.find(sourceId).map(SourceEntries::getEntries).orElse(Map.of()).entrySet().stream()
                .map(e -> new CatalogRow(e.getKey(), e.getValue(), byIdentifier.get(e.getKey())))
                .sorted(Comparator.comparing((CatalogRow row) -> Objects.requireNonNullElse(row.entry().getName(), row.identifier()), String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /**
     * Configured comics of a source whose identifier its catalog doesn't list. Empty when the catalog was never read.
     */
    public List<ComicItem> orphans(String sourceId) {
        Optional<ComicSource> source = sources.find(sourceId);
        Optional<SourceEntries> catalog = repository.find(sourceId);
        if (source.isEmpty() || catalog.isEmpty() || catalog.get().getLastRefreshed() == null) {
            return List.of();
        }
        Set<String> listed = catalog.get().getEntries().keySet();
        return source.get().comicsIn(comics.getAllComics()).stream()
                .filter(comic -> !listed.contains(source.get().identifierFor(comic)))
                .toList();
    }

    /**
     * The comic added from a catalog, or the problems that stopped it.
     */
    public record AddResult(ComicItem comic, List<Problem> problems) {
    }

    /**
     * Configures a catalog comic with defaults: its catalog name and author, the source and identifier, the source's publication days (daily when
     * it names none), and the start its catalog entry reports. Then queues its avatar
     * (copied from the catalog thumbnail when that is cached) and, when no start is known, start detection.
     */
    public AddResult addFromCatalog(String sourceId, String identifier, boolean active, boolean enabled) {
        Optional<ComicSource> found = sources.find(sourceId);
        if (found.isEmpty()) {
            return new AddResult(null, List.of(new Problem("source", "Unknown source \"" + sourceId + "\"")));
        }
        ComicSource source = found.get();
        Optional<Entry> entry = repository.find(sourceId).map(c -> c.getEntries().get(identifier));
        if (entry.isEmpty()) {
            return new AddResult(null, List.of(new Problem("identifier", "\"" + identifier + "\" is not in the " + source.displayName() + " catalog")));
        }

        ComicItem.ComicItemBuilder builder = ComicItem.builder()
                .name(entry.get().getName())
                .author(entry.get().getAuthor())
                .description(entry.get().getDescription())
                .source(sourceId)
                .sourceIdentifier(identifier)
                .active(active)
                .enabled(enabled);
        if (!source.publicationDays().isEmpty()) {
            builder.publicationDays(source.publicationDays());
        }
        if (source.indexed()) {
            builder.firstStripNumber(Objects.requireNonNullElse(entry.get().getStartStripNumber(), 1)).startSource(StartSource.DETECTED);
        } else if (entry.get().getStartDate() != null) {
            builder.sourceStartDate(entry.get().getStartDate()).startSource(StartSource.DETECTED);
        }
        ComicItem comic = builder.build();

        List<Problem> problems = validator.validateNew(comic);
        if (!problems.isEmpty()) {
            return new AddResult(null, problems);
        }
        Optional<ComicItem> created = comics.createComic(comic);
        if (created.isEmpty()) {
            return new AddResult(null, List.of(new Problem("identifier", "The comic could not be saved")));
        }
        log.info("AUDIT comic added from catalog: id={}, name={}, source={}/{}, active={}, enabled={}", created.get().getId(), created.get().getName(), sourceId,
                identifier, active, enabled);
        avatars.requestAvatar(created.get().getId());
        if (created.get().getStartSource() == null) {
            starts.requestStartDetection(created.get().getId());
        }
        return new AddResult(created.get(), List.of());
    }
}
