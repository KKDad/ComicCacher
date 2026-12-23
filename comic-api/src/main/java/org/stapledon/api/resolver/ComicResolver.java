package org.stapledon.api.resolver;

import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.StripLoaderKey;
import org.stapledon.common.dto.StripLoaderKey.DateStripKey;
import org.stapledon.common.dto.StripLoaderKey.BoundaryStripKey;
import org.stapledon.common.dto.ComicNavigationResult;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.management.StripQueryService;
import org.stapledon.metrics.collector.AccessMetricsCollector;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * GraphQL resolver for the comic queries and the fields of the Comic type. {@link ComicMutationResolver} has the mutations.
 */
@Slf4j
@Controller
public class ComicResolver {

    private final ComicRecordService comicRecords;
    private final StripQueryService stripQueries;
    private final AccessMetricsCollector accessMetricsCollector;
    private final ComicVisibility visibility;
    private final String externalBaseUrl;

    /**
     * Constructs a ComicResolver with required dependencies.
     */
    public ComicResolver(ComicRecordService comicRecords, StripQueryService stripQueries,
                         AccessMetricsCollector accessMetricsCollector,
                         ComicVisibility visibility,
                         @Value("${app.external-base-url:}") String externalBaseUrl) {
        this.comicRecords = comicRecords;
        this.stripQueries = stripQueries;
        this.accessMetricsCollector = accessMetricsCollector;
        this.visibility = visibility;
        this.externalBaseUrl = externalBaseUrl;
    }

    // =========================================================================
    // Queries
    // =========================================================================

    /**
     * Get paginated list of comics with optional filtering. Hidden comics are left out unless an admin asks for them with {@code includeHidden}.
     */
    @QueryMapping
    @PreAuthorize("isAuthenticated()")
    public ComicConnection comics(
            @Argument String search,
            @Argument Boolean active,
            @Argument Boolean enabled,
            @Argument Boolean includeHidden,
            @Argument Integer first,
            @Argument String after) {

        int limit = first != null ? Math.min(first, 50) : 20;

        List<Comic> allComics = Boolean.TRUE.equals(includeHidden) && visibility.callerIsAdmin()
                ? comicRecords.getAllComics()
                : comicRecords.getAllComics().stream().filter(Comic::isEnabled).toList();

        // Apply filters
        List<Comic> filtered = allComics.stream()
                .filter(c -> enabled == null || c.isEnabled() == enabled)
                .filter(c -> active == null || c.isActive() == active)
                .filter(c -> search == null || matchesSearch(c, search))
                .toList();

        // Apply cursor-based pagination
        int startIndex = 0;
        if (after != null) {
            int afterId = decodeCursor(after);
            for (int i = 0; i < filtered.size(); i++) {
                if (filtered.get(i).getId() == afterId) {
                    startIndex = i + 1;
                    break;
                }
            }
        }

        List<Comic> page = filtered.stream()
                .skip(startIndex)
                .limit(limit + 1L) // Fetch one extra to check hasNextPage
                .toList();

        boolean hasNextPage = page.size() > limit;
        if (hasNextPage) {
            page = page.subList(0, limit);
        }

        List<ComicEdge> edges = page.stream()
                .map(c -> new ComicEdge(c, encodeCursor(c.getId())))
                .toList();

        PageInfo pageInfo = new PageInfo(
                hasNextPage,
                startIndex > 0,
                edges.isEmpty() ? null : edges.getFirst().cursor(),
                edges.isEmpty() ? null : edges.getLast().cursor());

        return new ComicConnection(edges, pageInfo, filtered.size());
    }

    /**
     * Get a specific comic by ID.
     */
    @QueryMapping
    @PreAuthorize("isAuthenticated()")
    public Comic comic(@Argument int id) {
        return visibility.visible(comicRecords.getComic(id))
                .orElse(null);
    }

    /**
     * Get a comic strip directly by comic ID and date.
     * More efficient than querying comic.strip when you only need the strip.
     * Also tracks access metrics for the comic.
     */
    @QueryMapping
    @PreAuthorize("isAuthenticated()")
    public CompletableFuture<ComicStrip> strip(
            @Argument int comicId,
            @Argument LocalDate date,
            DataLoader<StripLoaderKey, ComicNavigationResult> stripLoader) {

        long start = System.currentTimeMillis();
        return visibility.visible(comicRecords.getComic(comicId))
                .map(comic -> {
                    StripLoaderKey key = new DateStripKey(comicId, comic.getName(), date);
                    return stripLoader.load(key)
                            .thenApply(result -> {
                                accessMetricsCollector.trackAccess(
                                        comic.getName(), result.isFound(), System.currentTimeMillis() - start);
                                return toComicStrip(comicId, result);
                            });
                })
                .orElse(CompletableFuture.completedFuture(null));
    }

    /**
     * Resolve strip field for Comic type - get strip for specific date.
     * Uses DataLoader to batch multiple strip requests and prevent N+1 queries.
     */
    @SchemaMapping(typeName = "Comic", field = "strip")
    public CompletableFuture<ComicStrip> strip(
            Comic comic,
            @Argument LocalDate date,
            DataLoader<StripLoaderKey, ComicNavigationResult> stripLoader) {

        LocalDate targetDate = date != null ? date : comic.getNewest();
        if (targetDate == null) {
            return CompletableFuture.completedFuture(null);
        }

        StripLoaderKey key = new DateStripKey(
                comic.getId(),
                comic.getName(),
                targetDate);

        return stripLoader.load(key)
                .thenApply(result -> toComicStrip(comic.getId(), result));
    }

    /**
     * Get a random comic strip, optionally from a specific comic.
     */
    @QueryMapping
    @PreAuthorize("isAuthenticated()")
    public ComicStrip randomStrip(@Argument Integer comicId) {
        if (comicId != null) {
            if (visibility.visible(comicRecords.getComic(comicId)).isEmpty()) {
                return null;
            }
            return stripQueries.getRandomDate(comicId)
                    .map(date -> {
                        ComicNavigationResult result = stripQueries.getStripWithNavigation(comicId, date);
                        return toComicStrip(comicId, result);
                    })
                    .orElse(null);
        }

        // No comicId — pick a random comic, then a random date
        List<Comic> allComics = visibility.visible(comicRecords.getAllComics());
        if (allComics.isEmpty()) {
            return null;
        }
        int randomIndex = ThreadLocalRandom.current().nextInt(allComics.size());
        Comic comic = allComics.get(randomIndex);
        return stripQueries.getRandomDate(comic.getId())
                .map(date -> {
                    ComicNavigationResult result = stripQueries.getStripWithNavigation(comic.getId(), date);
                    return toComicStrip(comic.getId(), result);
                })
                .orElse(null);
    }

    /**
     * Search comics by query string.
     */
    @QueryMapping
    @PreAuthorize("isAuthenticated()")
    public SearchResults search(@Argument String query, @Argument Integer limit) {
        int maxResults = limit != null ? Math.min(limit, 50) : 20;

        List<Comic> matched = visibility.visible(comicRecords.getAllComics()).stream()
                .filter(c -> matchesSearch(c, query))
                .limit(maxResults)
                .toList();

        return new SearchResults(matched, matched.size(), query);
    }

    // =========================================================================
    // SchemaMapping for Comic fields
    // =========================================================================

    /**
     * Resolves oldest field for Comic type from the authoritative index.
     */
    @SchemaMapping(typeName = "Comic", field = "oldest")
    public LocalDate oldest(Comic comic) {
        return stripQueries.getOldestStripDate(comic.getId())
                .orElse(comic.getOldest());
    }

    /**
     * Resolves newest field for Comic type from the authoritative index.
     */
    @SchemaMapping(typeName = "Comic", field = "newest")
    public LocalDate newest(Comic comic) {
        return stripQueries.getNewestStripDate(comic.getId())
                .orElse(comic.getNewest());
    }

    /**
     * Resolve avatarUrl field for Comic type.
     */
    @SchemaMapping(typeName = "Comic", field = "avatarUrl")
    public String avatarUrl(Comic comic) {
        return comic.isAvatarAvailable()
                ? externalBaseUrl + "/api/v1/comics/" + comic.getId() + "/avatar"
                : null;
    }

    /**
     * Resolve firstStrip field for Comic type.
     * Uses DataLoader for efficient batching when multiple comics are queried.
     */
    @SchemaMapping(typeName = "Comic", field = "firstStrip")
    public CompletableFuture<ComicStrip> firstStrip(
            Comic comic,
            DataLoader<StripLoaderKey, ComicNavigationResult> stripLoader) {
        StripLoaderKey key = BoundaryStripKey.first(comic.getId(), comic.getName());
        return stripLoader.load(key)
                .thenApply(result -> toComicStrip(comic.getId(), result));
    }

    /**
     * Resolve lastStrip field for Comic type.
     * Uses DataLoader for efficient batching when multiple comics are queried.
     */
    @SchemaMapping(typeName = "Comic", field = "lastStrip")
    public CompletableFuture<ComicStrip> lastStrip(
            Comic comic,
            DataLoader<StripLoaderKey, ComicNavigationResult> stripLoader) {
        StripLoaderKey key = BoundaryStripKey.last(comic.getId(), comic.getName());
        return stripLoader.load(key)
                .thenApply(result -> toComicStrip(comic.getId(), result));
    }

    /**
     * Resolve stripWindow field for Comic type.
     * Returns a window of strips centered on a date, in chronological order.
     */
    @SchemaMapping(typeName = "Comic", field = "stripWindow")
    public List<ComicStrip> stripWindow(
            Comic comic,
            @Argument LocalDate center,
            @Argument int before,
            @Argument int after) {

        int cappedBefore = Math.min(before, 20);
        int cappedAfter = Math.min(after, 20);

        return stripQueries.getStripWindow(comic.getId(), center, cappedBefore, cappedAfter)
                .stream()
                .map(result -> toComicStrip(comic.getId(), result))
                .toList();
    }

    /**
     * Resolve strips field for Comic type: the strips for up to 30 dates, in the order given.
     * Uses DataLoader, so all the dates in a query are loaded in one batch.
     */
    @SchemaMapping(typeName = "Comic", field = "strips")
    public CompletableFuture<List<ComicStrip>> strips(
            Comic comic,
            @Argument List<LocalDate> dates,
            DataLoader<StripLoaderKey, ComicNavigationResult> stripLoader) {

        List<StripLoaderKey> keys = dates.stream()
                .limit(30)
                .<StripLoaderKey>map(date -> new DateStripKey(comic.getId(), comic.getName(), date))
                .toList();

        return stripLoader.loadMany(keys)
                .thenApply(results -> results.stream().map(result -> toComicStrip(comic.getId(), result)).toList());
    }

    // =========================================================================
    // Helper Methods
    // =========================================================================

    private boolean matchesSearch(Comic comic, String query) {
        String lowerQuery = query.toLowerCase();
        return matchesField(comic.getName(), lowerQuery)
            || matchesField(comic.getAuthor(), lowerQuery)
            || matchesField(comic.getDescription(), lowerQuery);
    }

    private boolean matchesField(String field, String lowerQuery) {
        return Optional.ofNullable(field)
                       .map(String::toLowerCase)
                       .map(s -> s.contains(lowerQuery))
                       .orElse(false);
    }

    private String encodeCursor(int id) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(("comic:" + id).getBytes());
    }

    private int decodeCursor(String cursor) {
        String decoded = new String(Base64.getUrlDecoder().decode(cursor));
        return Integer.parseInt(decoded.replace("comic:", ""));
    }

    private ComicStrip toComicStrip(int comicId, ComicNavigationResult result) {
        if (!result.isFound()) {
            // Return navigation hints even when strip not found.
            // Fall back to requestedDate when currentDate is null (not-found results).
            LocalDate date = result.getCurrentDate() != null ? result.getCurrentDate() : result.getRequestedDate();
            // The first or last strip of a comic that has none: there is no date to give, and the schema needs one
            if (date == null) {
                return null;
            }
            return new ComicStrip(
                    date,
                    false,
                    null,
                    null,
                    null,
                    null,
                    null,
                    List.of(),
                    ComicStrip.navStub(result.getNearestPreviousDate()),
                    ComicStrip.navStub(result.getNearestNextDate()));
        }
        String imageUrl = result.getCurrentDate() != null
                ? externalBaseUrl + "/api/v1/comics/" + comicId + "/strip/" + result.getCurrentDate()
                : null;

        Optional<ImageDto> image = Optional.ofNullable(result.getImage());
        Integer width = image.map(ImageDto::getWidth).orElse(null);
        Integer height = image.map(ImageDto::getHeight).orElse(null);
        String transcript = image.map(ImageDto::getTranscript).orElse(null);
        String altText = image.map(ImageDto::getAltText).orElse(null);

        return new ComicStrip(
                result.getCurrentDate(),
                result.isFound(),
                imageUrl,
                width,
                height,
                transcript,
                altText,
                stripImages(imageUrl, result.getImage()),
                ComicStrip.navStub(result.getNearestPreviousDate()),
                ComicStrip.navStub(result.getNearestNextDate()));
    }

    /** The strip's images in order, the first being the one the strip's own fields describe. */
    private static List<StripImageView> stripImages(String imageUrl, ImageDto first) {
        if (imageUrl == null || first == null) {
            return List.of();
        }
        List<StripImageView> images = new ArrayList<>();
        images.add(new StripImageView(imageUrl, first.getWidth(), first.getHeight(), first.getAltText()));
        first.getExtraImages().forEach(extra -> images.add(new StripImageView(imageUrl + "/" + (images.size() + 1), extra.width(), extra.height(), extra.altText())));
        return images;
    }

    // =========================================================================
    // Record Types for GraphQL
    // =========================================================================

    public record ComicConnection(List<ComicEdge> edges, PageInfo pageInfo, int totalCount) {
    }

    public record ComicEdge(Comic node, String cursor) {
    }

    public record PageInfo(boolean hasNextPage, boolean hasPreviousPage, String startCursor, String endCursor) {
    }

    public record ComicStrip(LocalDate date, boolean available, String imageUrl, Integer width, Integer height,
            String transcript, String altText, List<StripImageView> images, ComicStrip previous, ComicStrip next) {

        /** Navigation-only stub with just a date (used for previous/next links). */
        static ComicStrip navStub(LocalDate date) {
            return date != null ? new ComicStrip(date, false, null, null, null, null, null, List.of(), null, null) : null;
        }
    }

    /** One image of a strip. */
    public record StripImageView(String url, Integer width, Integer height, String altText) {
    }

    public record SearchResults(List<Comic> comics, int totalCount, String query) {
    }
}
