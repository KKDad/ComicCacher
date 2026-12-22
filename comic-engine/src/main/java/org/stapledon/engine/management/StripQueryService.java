package org.stapledon.engine.management;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ComicNavigationResult;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.StripLoaderKey;
import org.stapledon.common.dto.StripLoaderKey.BoundaryStripKey;
import org.stapledon.common.dto.StripLoaderKey.DateStripKey;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.util.Direction;

/**
 * Reads stored strips: a strip on a date, its neighbours, windows and random dates. Nothing is cached here; every answer comes from storage.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripQueryService {

    private final ComicRecordService comics;
    private final ComicStorageFacade storageFacade;

    /**
     * Gets a comic strip for the specified comic on the exact date requested.
     */
    public Optional<ImageDto> getComicStripOnDate(int comicId, LocalDate date) {
        return comics.getComic(comicId).flatMap(comic -> storageFacade.getComicStrip(ComicIdentifier.from(comic), date));
    }

    /**
     * Gets a comic strip for the specified comic on the exact date requested,
     * including navigation boundaries (previous/next dates).
     * This differs from getComicStripOnDate which returns only the image data
     * without navigation information.
     */
    public ComicNavigationResult getComicStripWithNavigation(int comicId, LocalDate date) {
        return comics.getComic(comicId)
                .map(comic -> withNavigation(comic, date))
                .orElseGet(() -> ComicNavigationResult.notFound("NO_COMICS_AVAILABLE", date, null, null));
    }

    /**
     * Batch loads comic strips with navigation info for multiple keys.
     * More efficient than individual calls when loading multiple strips.
     * This method groups requests by comic and processes them efficiently.
     */
    public Map<StripLoaderKey, ComicNavigationResult> getComicStripsWithNavigation(Set<StripLoaderKey> keys) {
        if (keys == null || keys.isEmpty()) {
            return Collections.emptyMap();
        }

        log.debug("Batch loading {} comic strips", keys.size());

        // Group by comicId for efficient processing
        Map<Integer, List<StripLoaderKey>> byComic = keys.stream()
                .collect(Collectors.groupingBy(StripLoaderKey::comicId));

        Map<StripLoaderKey, ComicNavigationResult> results = new HashMap<>();

        byComic.forEach((comicId, comicKeys) ->
            comics.getComic(comicId).ifPresentOrElse(
                comic -> comicKeys.forEach(key -> {
                    ComicNavigationResult result = switch (key) {
                        case DateStripKey dateKey -> withNavigation(comic, dateKey.date());
                        case BoundaryStripKey boundaryKey -> boundaryStrip(comic, boundaryKey.direction());
                    };
                    results.put(key, result);
                }),
                () -> comicKeys.forEach(key -> {
                    LocalDate dateForResult = switch (key) {
                        case DateStripKey dateKey -> dateKey.date();
                        case BoundaryStripKey boundaryKey -> null;
                    };
                    results.put(key, ComicNavigationResult.notFound(
                            "NO_COMICS_AVAILABLE", dateForResult, null, null));
                })
            )
        );

        return results;
    }

    /**
     * Gets a window of strips centered on a date.
     * Returns up to `before` older strips + the center strip + up to `after` newer strips,
     * in chronological order.
     */
    public List<ComicNavigationResult> getStripWindow(int comicId, LocalDate center, int before, int after) {
        return comics.getComic(comicId)
                .map(comic -> {
                    ComicIdentifier identifier = ComicIdentifier.from(comic);
                    List<LocalDate> dates = new ArrayList<>();

                    // Walk backward from center to collect `before` dates
                    LocalDate cursor = center;
                    for (int i = 0; i < before; i++) {
                        Optional<LocalDate> prev = storageFacade.getPreviousDateWithComic(identifier, cursor);
                        if (prev.isEmpty()) {
                            break;
                        }
                        dates.addFirst(prev.get());
                        cursor = prev.get();
                    }

                    // Add center
                    dates.add(center);

                    // Walk forward from center to collect `after` dates
                    cursor = center;
                    for (int i = 0; i < after; i++) {
                        Optional<LocalDate> next = storageFacade.getNextDateWithComic(identifier, cursor);
                        if (next.isEmpty()) {
                            break;
                        }
                        dates.add(next.get());
                        cursor = next.get();
                    }

                    // Fetch navigation results for each date
                    return dates.stream()
                            .map(date -> withNavigation(comic, date))
                            .toList();
                })
                .orElse(List.of());
    }

    /**
     * Gets a random available date for the specified comic.
     */
    public Optional<LocalDate> getRandomDate(int comicId) {
        return comics.getComic(comicId)
                .flatMap(comic -> {
                    List<LocalDate> dates = storageFacade.getAvailableDates(ComicIdentifier.from(comic));
                    if (dates.isEmpty()) {
                        return Optional.empty();
                    }
                    int index = ThreadLocalRandom.current().nextInt(dates.size());
                    return Optional.of(dates.get(index));
                });
    }

    /**
     * Gets the newest date with a comic strip for the specified comic.
     */
    public Optional<LocalDate> getNewestDateWithComic(int comicId) {
        return comics.getComic(comicId).flatMap(comic -> storageFacade.getNewestDateWithComic(ComicIdentifier.from(comic)));
    }

    /**
     * Gets the oldest date with a comic strip for the specified comic.
     */
    public Optional<LocalDate> getOldestDateWithComic(int comicId) {
        return comics.getComic(comicId).flatMap(comic -> storageFacade.getOldestDateWithComic(ComicIdentifier.from(comic)));
    }

    private ComicNavigationResult withNavigation(ComicItem comic, LocalDate date) {
        ComicIdentifier identifier = ComicIdentifier.from(comic);
        log.debug("getComicStripWithNavigation: comicId={}, comicName={}, date={}", comic.getId(), comic.getName(), date);

        try {
            // Calculate navigation boundaries
            LocalDate nearestPrev = storageFacade.getPreviousDateWithComic(identifier, date).orElse(null);
            LocalDate nearestNext = storageFacade.getNextDateWithComic(identifier, date).orElse(null);

            // Get the image for the exact date requested
            return storageFacade.getComicStripInfo(identifier, date)
                    .map(image -> {
                        log.debug("Found comic strip for {} on {}, prev={}, next={}",
                                comic.getName(), date, nearestPrev, nearestNext);
                        return ComicNavigationResult.found(image, nearestPrev, nearestNext);
                    })
                    .orElseGet(() -> {
                        log.debug("No comic strip found for {} on {}, returning navigation hints: prev={}, next={}",
                                comic.getName(), date, nearestPrev, nearestNext);
                        return ComicNavigationResult.notFound("NOT_AVAILABLE", date, nearestPrev, nearestNext);
                    });
        } catch (Exception e) {
            log.error("Error retrieving comic strip on exact date: {}", e.getMessage(), e);
            return ComicNavigationResult.notFound("ERROR", date, null, null);
        }
    }

    /**
     * The first strip going forward, the last one going backward.
     */
    private ComicNavigationResult boundaryStrip(ComicItem comic, Direction direction) {
        try {
            ComicIdentifier identifier = ComicIdentifier.from(comic);

            // Get the date based on direction
            Optional<LocalDate> dateOpt = direction == Direction.FORWARD
                    ? storageFacade.getOldestDateWithComic(identifier)
                    : storageFacade.getNewestDateWithComic(identifier);

            return dateOpt
                    .flatMap(date -> storageFacade.getComicStripInfo(identifier, date)
                            .map(image -> {
                                LocalDate nearestPrev = storageFacade.getPreviousDateWithComic(identifier, date)
                                        .orElse(null);
                                LocalDate nearestNext = storageFacade.getNextDateWithComic(identifier, date)
                                        .orElse(null);
                                return ComicNavigationResult.found(image, nearestPrev, nearestNext);
                            }))
                    .orElseGet(() -> ComicNavigationResult.notFound("NO_COMICS_AVAILABLE", null, null, null));
        } catch (Exception e) {
            log.error("Error retrieving comic strip for {}", comic.getName(), e);
            return ComicNavigationResult.notFound("ERROR", null, null, null);
        }
    }
}
