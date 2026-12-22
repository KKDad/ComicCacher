package org.stapledon.api.resolver;

import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.StripLoaderKey;
import org.stapledon.common.dto.StripLoaderKey.DateStripKey;
import org.stapledon.common.dto.StripLoaderKey.BoundaryStripKey;
import org.stapledon.common.dto.ComicNavigationResult;
import org.stapledon.common.dto.StartSource;
import org.stapledon.common.model.ComicNotFoundException;
import org.stapledon.common.model.ComicOperationException;
import org.stapledon.api.dto.ErrorCode;
import org.stapledon.api.dto.payload.MutationPayloads.CreateComicPayload;
import org.stapledon.api.dto.payload.MutationPayloads.DeleteComicPayload;
import org.stapledon.api.dto.payload.MutationPayloads.UpdateComicPayload;
import org.stapledon.api.dto.payload.UserError;
import org.stapledon.engine.management.ManagementFacade;
import org.stapledon.engine.source.ComicValidator;
import org.stapledon.engine.source.ComicValidator.Problem;
import org.stapledon.metrics.collector.AccessMetricsCollector;

import java.time.DayOfWeek;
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
 * GraphQL resolver for Comic operations.
 * Implements queries and mutations defined in comics-schema.graphql.
 */
@Slf4j
@Controller
public class ComicResolver {

    private final ManagementFacade comicManagementFacade;
    private final AccessMetricsCollector accessMetricsCollector;
    private final ComicVisibility visibility;
    private final ComicValidator validator;
    private final String externalBaseUrl;

    /**
     * Constructs a ComicResolver with required dependencies.
     */
    public ComicResolver(ManagementFacade comicManagementFacade,
                         AccessMetricsCollector accessMetricsCollector,
                         ComicVisibility visibility,
                         ComicValidator validator,
                         @Value("${app.external-base-url:}") String externalBaseUrl) {
        this.comicManagementFacade = comicManagementFacade;
        this.accessMetricsCollector = accessMetricsCollector;
        this.visibility = visibility;
        this.validator = validator;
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

        List<ComicItem> allComics = Boolean.TRUE.equals(includeHidden) && visibility.callerIsAdmin()
                ? comicManagementFacade.getAllComics()
                : comicManagementFacade.getAllComics().stream().filter(ComicItem::isEnabled).toList();

        // Apply filters
        List<ComicItem> filtered = allComics.stream()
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

        List<ComicItem> page = filtered.stream()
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
    public ComicItem comic(@Argument int id) {
        return visibility.visible(comicManagementFacade.getComic(id))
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
        return visibility.visible(comicManagementFacade.getComic(comicId))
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
            ComicItem comic,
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
            if (visibility.visible(comicManagementFacade.getComic(comicId)).isEmpty()) {
                return null;
            }
            return comicManagementFacade.getRandomDate(comicId)
                    .map(date -> {
                        ComicNavigationResult result = comicManagementFacade.getComicStripWithNavigation(comicId, date);
                        return toComicStrip(comicId, result);
                    })
                    .orElse(null);
        }

        // No comicId — pick a random comic, then a random date
        List<ComicItem> allComics = visibility.visible(comicManagementFacade.getAllComics());
        if (allComics.isEmpty()) {
            return null;
        }
        int randomIndex = ThreadLocalRandom.current().nextInt(allComics.size());
        ComicItem comic = allComics.get(randomIndex);
        return comicManagementFacade.getRandomDate(comic.getId())
                .map(date -> {
                    ComicNavigationResult result = comicManagementFacade.getComicStripWithNavigation(comic.getId(), date);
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

        List<ComicItem> matched = visibility.visible(comicManagementFacade.getAllComics()).stream()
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
    public LocalDate oldest(ComicItem comic) {
        return comicManagementFacade.getOldestDateWithComic(comic.getId())
                .orElse(comic.getOldest());
    }

    /**
     * Resolves newest field for Comic type from the authoritative index.
     */
    @SchemaMapping(typeName = "Comic", field = "newest")
    public LocalDate newest(ComicItem comic) {
        return comicManagementFacade.getNewestDateWithComic(comic.getId())
                .orElse(comic.getNewest());
    }

    /**
     * Resolve avatarUrl field for Comic type.
     */
    @SchemaMapping(typeName = "Comic", field = "avatarUrl")
    public String avatarUrl(ComicItem comic) {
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
            ComicItem comic,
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
            ComicItem comic,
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
            ComicItem comic,
            @Argument LocalDate center,
            @Argument int before,
            @Argument int after) {

        int cappedBefore = Math.min(before, 20);
        int cappedAfter = Math.min(after, 20);

        return comicManagementFacade.getStripWindow(comic.getId(), center, cappedBefore, cappedAfter)
                .stream()
                .map(result -> toComicStrip(comic.getId(), result))
                .toList();
    }

    /**
     * Resolve strips field for Comic type — batch fetch strips for multiple dates.
     */
    @SchemaMapping(typeName = "Comic", field = "strips")
    public List<ComicStrip> strips(
            ComicItem comic,
            @Argument List<LocalDate> dates) {

        List<LocalDate> cappedDates = dates.stream().limit(30).toList();

        return cappedDates.stream()
                .map(date -> {
                    ComicNavigationResult result = comicManagementFacade.getComicStripWithNavigation(comic.getId(), date);
                    return toComicStrip(comic.getId(), result);
                })
                .toList();
    }

    // =========================================================================
    // Mutations
    // =========================================================================

    /**
     * Create a new comic. Its id is assigned. A start value given here is recorded as set by an admin.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public CreateComicPayload createComic(@Argument CreateComicInput input) {
        boolean manualStart = input.sourceStartDate() != null || input.firstStripNumber() != null;
        ComicItem newComic = ComicItem.builder()
                .name(input.name())
                .author(input.author())
                .description(input.description())
                .enabled(Optional.ofNullable(input.enabled()).orElse(true))
                .active(Optional.ofNullable(input.active()).orElse(true))
                .source(input.source())
                .sourceIdentifier(input.sourceIdentifier())
                .publicationDays(input.publicationDays())
                .firstStripNumber(input.firstStripNumber())
                .lastStripNumber(input.lastStripNumber())
                .sourceStartDate(input.sourceStartDate())
                .startSource(manualStart ? StartSource.MANUAL : null)
                .build();

        List<UserError> errors = toUserErrors(validator.validateNew(newComic));
        if (!errors.isEmpty()) {
            return new CreateComicPayload(null, errors);
        }

        ComicItem created = comicManagementFacade.createComic(newComic)
                .orElseThrow(ComicOperationException::createFailed);
        log.info("AUDIT comic created: id={}, name={}, source={}/{}", created.getId(), created.getName(), created.getSource(), created.getSourceIdentifier());
        return new CreateComicPayload(created, List.of());
    }

    /**
     * Update an existing comic. Only the fields given change. A new start value is recorded as set by an admin.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public UpdateComicPayload updateComic(@Argument int id, @Argument UpdateComicInput input) {
        ComicItem existing = comicManagementFacade.getComic(id)
                .orElseThrow(() -> new ComicNotFoundException(id));

        List<UserError> errors = toUserErrors(validator.validateUpdate(existing, withInput(existing, input)));
        if (!errors.isEmpty()) {
            return new UpdateComicPayload(null, errors);
        }

        ComicItem result = comicManagementFacade.updateComic(id, current -> withInput(current, input))
                .orElseThrow(() -> ComicOperationException.updateFailed(id));
        log.info("AUDIT comic updated: id={}, name={}, changed fields: {}", id, result.getName(), input.changedFields());
        return new UpdateComicPayload(result, List.of());
    }

    /**
     * Delete a comic and its strips. An unknown id and a failure to remove the files are reported as errors.
     */
    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public DeleteComicPayload deleteComic(@Argument int id) {
        if (comicManagementFacade.getComic(id).isEmpty()) {
            return new DeleteComicPayload(false, List.of(new UserError("Comic " + id + " not found", "id", ErrorCode.COMIC_NOT_FOUND)));
        }
        boolean deleted = comicManagementFacade.deleteComic(id);
        log.info("AUDIT comic delete: id={}, deleted={}", id, deleted);
        List<UserError> errors = deleted ? List.of()
                : List.of(new UserError("The comic could not be deleted from storage. It is still listed; try again.", "id", ErrorCode.INTERNAL_ERROR));
        return new DeleteComicPayload(deleted, errors);
    }

    // =========================================================================
    // Helper Methods
    // =========================================================================

    /**
     * The comic with the fields the input gives.
     */
    private static ComicItem withInput(ComicItem comic, UpdateComicInput input) {
        ComicItem.ComicItemBuilder builder = comic.toBuilder();
        Optional.ofNullable(input.name()).ifPresent(builder::name);
        Optional.ofNullable(input.author()).ifPresent(builder::author);
        Optional.ofNullable(input.description()).ifPresent(builder::description);
        Optional.ofNullable(input.enabled()).ifPresent(builder::enabled);
        Optional.ofNullable(input.active()).ifPresent(builder::active);
        Optional.ofNullable(input.source()).ifPresent(builder::source);
        Optional.ofNullable(input.sourceIdentifier()).ifPresent(builder::sourceIdentifier);
        Optional.ofNullable(input.publicationDays()).ifPresent(builder::publicationDays);
        Optional.ofNullable(input.firstStripNumber()).ifPresent(builder::firstStripNumber);
        Optional.ofNullable(input.lastStripNumber()).ifPresent(builder::lastStripNumber);
        Optional.ofNullable(input.sourceStartDate()).ifPresent(builder::sourceStartDate);
        if (input.sourceStartDate() != null || input.firstStripNumber() != null) {
            builder.startSource(StartSource.MANUAL);
        }
        return builder.build();
    }

    private static List<UserError> toUserErrors(List<Problem> problems) {
        return problems.stream()
                .map(problem -> new UserError(problem.message(), "input." + problem.field(), ErrorCode.VALIDATION_ERROR))
                .toList();
    }

    private boolean matchesSearch(ComicItem comic, String query) {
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
            return new ComicStrip(
                    date,
                    false,
                    null,
                    null,
                    null,
                    null,
                    null,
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
                ComicStrip.navStub(result.getNearestPreviousDate()),
                ComicStrip.navStub(result.getNearestNextDate()));
    }

    // =========================================================================
    // Record Types for GraphQL
    // =========================================================================

    public record ComicConnection(List<ComicEdge> edges, PageInfo pageInfo, int totalCount) {
    }

    public record ComicEdge(ComicItem node, String cursor) {
    }

    public record PageInfo(boolean hasNextPage, boolean hasPreviousPage, String startCursor, String endCursor) {
    }

    public record ComicStrip(LocalDate date, boolean available, String imageUrl, Integer width, Integer height,
            String transcript, String altText, ComicStrip previous, ComicStrip next) {

        /** Navigation-only stub with just a date (used for previous/next links). */
        static ComicStrip navStub(LocalDate date) {
            return date != null ? new ComicStrip(date, false, null, null, null, null, null, null, null) : null;
        }
    }

    public record SearchResults(List<ComicItem> comics, int totalCount, String query) {
    }

    public record CreateComicInput(String name, String author, String description, Boolean enabled, Boolean active, String source,
            String sourceIdentifier, List<DayOfWeek> publicationDays, Integer firstStripNumber, Integer lastStripNumber, LocalDate sourceStartDate) {
    }

    public record UpdateComicInput(String name, String author, String description, Boolean enabled, Boolean active, String source,
            String sourceIdentifier, List<DayOfWeek> publicationDays, Integer firstStripNumber, Integer lastStripNumber, LocalDate sourceStartDate) {

        /** The fields this update sets, with their new values, for the audit log. */
        String changedFields() {
            List<String> changed = new ArrayList<>();
            addIfSet(changed, "name", name);
            addIfSet(changed, "author", author);
            addIfSet(changed, "description", description);
            addIfSet(changed, "enabled", enabled);
            addIfSet(changed, "active", active);
            addIfSet(changed, "source", source);
            addIfSet(changed, "sourceIdentifier", sourceIdentifier);
            addIfSet(changed, "publicationDays", publicationDays);
            addIfSet(changed, "firstStripNumber", firstStripNumber);
            addIfSet(changed, "lastStripNumber", lastStripNumber);
            addIfSet(changed, "sourceStartDate", sourceStartDate);
            return String.join(", ", changed);
        }

        private static void addIfSet(List<String> changed, String field, Object value) {
            if (value != null) {
                changed.add(field + "=" + value);
            }
        }
    }
}
