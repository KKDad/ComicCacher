package org.stapledon.api.resolver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.dataloader.DataLoader;
import org.dataloader.DataLoaderFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicNavigationResult;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.StripImage;
import org.stapledon.common.dto.StripLoaderKey;
import org.stapledon.common.dto.StripLoaderKey.DateStripKey;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.management.StripQueryService;
import org.stapledon.metrics.collector.AccessMetricsCollector;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Tests for ComicResolver query and schema mapping methods.
 */
@ExtendWith(MockitoExtension.class)
class ComicResolverTest {

    @Mock
    private ComicRecordService comicRecords;

    @Mock
    private StripQueryService stripQueries;

    @Mock
    private AccessMetricsCollector accessMetricsCollector;

    private ComicResolver resolver;

    private Comic testComic;
    private final LocalDate testDate = LocalDate.of(2026, 3, 15);

    @BeforeEach
    void setUp() {
        resolver = new ComicResolver(comicRecords, stripQueries, accessMetricsCollector, new ComicVisibility(), "http://localhost:8087");
        testComic = Comic.builder()
                .id(1)
                .name("Test Comic")
                .newest(testDate)
                .oldest(testDate.minusDays(30))
                .enabled(true)
                .build();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static void signInAs(String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("someone", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    // =========================================================================
    // randomStrip
    // =========================================================================

    @Nested
    class RandomStripTests {

        @Test
        void returnsStripFromSpecificComic() {
            when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic));
            when(stripQueries.getRandomDate(1)).thenReturn(Optional.of(testDate));
            when(stripQueries.getStripWithNavigation(1, testDate))
                    .thenReturn(ComicNavigationResult.found(
                            ImageDto.builder().mimeType("image/png").imageDate(testDate).build(),
                            testDate.minusDays(1), testDate.plusDays(1)));

            ComicResolver.ComicStrip result = resolver.randomStrip(1);

            assertThat(result).isNotNull();
            assertThat(result.available()).isTrue();
            assertThat(result.date()).isEqualTo(testDate);
            assertThat(result.imageUrl()).contains("/api/v1/comics/1/strip/" + testDate);
        }

        @Test
        void listsEveryImageOfTheStrip() {
            when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic));
            when(stripQueries.getRandomDate(1)).thenReturn(Optional.of(testDate));
            when(stripQueries.getStripWithNavigation(1, testDate)).thenReturn(ComicNavigationResult.found(
                    ImageDto.builder().imageDate(testDate).width(700).height(400).altText("One").extraImages(List.of(new StripImage(700, 900, "Two"))).build(), null, null));

            ComicResolver.ComicStrip strip = resolver.randomStrip(1);

            assertThat(strip.images()).containsExactly(
                    new ComicResolver.StripImageView(strip.imageUrl(), 700, 400, "One"),
                    new ComicResolver.StripImageView(strip.imageUrl() + "/2", 700, 900, "Two"));
        }

        @Test
        void returnsNullWhenComicHasNoDates() {
            when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic));
            when(stripQueries.getRandomDate(1)).thenReturn(Optional.empty());

            ComicResolver.ComicStrip result = resolver.randomStrip(1);

            assertThat(result).isNull();
        }

        @Test
        void returnsNullForUnknownComic() {
            ComicResolver.ComicStrip result = resolver.randomStrip(999);

            assertThat(result).isNull();
        }

        @Test
        void returnsNullForHiddenComicWhenNotAdmin() {
            signInAs("USER");
            when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic.toBuilder().enabled(false).build()));

            assertThat(resolver.randomStrip(1)).isNull();
            verify(stripQueries, never()).getRandomDate(anyInt());
        }

        @Test
        void neverPicksHiddenComicAtRandom() {
            signInAs("USER");
            when(comicRecords.getAllComics()).thenReturn(List.of(testComic.toBuilder().enabled(false).build()));

            assertThat(resolver.randomStrip(null)).isNull();
        }

        @Test
        void picksRandomComicWhenNoComicIdProvided() {
            when(comicRecords.getAllComics()).thenReturn(List.of(testComic));
            when(stripQueries.getRandomDate(1)).thenReturn(Optional.of(testDate));
            when(stripQueries.getStripWithNavigation(1, testDate))
                    .thenReturn(ComicNavigationResult.found(
                            ImageDto.builder().mimeType("image/png").imageDate(testDate).build(),
                            testDate.minusDays(1), null));

            ComicResolver.ComicStrip result = resolver.randomStrip(null);

            assertThat(result).isNotNull();
            assertThat(result.available()).isTrue();
        }

        @Test
        void returnsNullWhenNoComicsExist() {
            when(comicRecords.getAllComics()).thenReturn(List.of());

            ComicResolver.ComicStrip result = resolver.randomStrip(null);

            assertThat(result).isNull();
        }
    }

    // =========================================================================
    // randomStrip — not-found fallback
    // =========================================================================

    @Nested
    class RandomStripNotFoundTests {

        @Test
        void fallsBackToRequestedDateWhenCurrentDateIsNull() {
            LocalDate requestedDate = testDate.plusDays(5);
            when(comicRecords.getComic(1)).thenReturn(Optional.of(testComic));
            when(stripQueries.getRandomDate(1)).thenReturn(Optional.of(requestedDate));
            when(stripQueries.getStripWithNavigation(1, requestedDate))
                    .thenReturn(ComicNavigationResult.notFound("NOT_AVAILABLE", requestedDate,
                            testDate.plusDays(4), testDate.plusDays(6)));

            ComicResolver.ComicStrip result = resolver.randomStrip(1);

            assertThat(result).isNotNull();
            assertThat(result.available()).isFalse();
            assertThat(result.date()).isEqualTo(requestedDate);
            assertThat(result.previous()).isNotNull();
            assertThat(result.next()).isNotNull();
        }
    }

    // =========================================================================
    // stripWindow
    // =========================================================================

    @Nested
    class BoundaryStripTests {

        @ParameterizedTest
        @CsvSource({"true", "false"})
        void comicWithoutStripsHasNoFirstOrLastStrip(boolean first) {
            DataLoader<StripLoaderKey, ComicNavigationResult> loader = DataLoaderFactory.newDataLoader(keys -> CompletableFuture.completedFuture(
                    keys.stream().map(_ -> ComicNavigationResult.notFound("NO_STRIPS", null, null, null)).toList()));

            CompletableFuture<ComicResolver.ComicStrip> strip = first ? resolver.firstStrip(testComic, loader) : resolver.lastStrip(testComic, loader);
            loader.dispatch();

            assertThat(strip.join()).isNull();
        }
    }

    @Nested
    class StripWindowTests {

        @Test
        void returnsCorrectWindowInChronologicalOrder() {
            LocalDate day1 = testDate.minusDays(1);
            LocalDate day2 = testDate;
            LocalDate day3 = testDate.plusDays(1);

            ImageDto img = ImageDto.builder().mimeType("image/png").build();
            when(stripQueries.getStripWindow(1, testDate, 1, 1))
                    .thenReturn(List.of(
                            ComicNavigationResult.found(img, null, day2),
                            ComicNavigationResult.found(img, day1, day3),
                            ComicNavigationResult.found(img, day2, null)));

            List<ComicResolver.ComicStrip> result = resolver.stripWindow(testComic, testDate, 1, 1);

            assertThat(result).hasSize(3);
            assertThat(result).allMatch(ComicResolver.ComicStrip::available);
        }

        @ParameterizedTest
        @CsvSource({"0, 0", "10, 10", "20, 20", "25, 20", "50, 20"})
        void capsBeforeAndAfterValues(int requested, int expected) {
            when(stripQueries.getStripWindow(1, testDate, expected, expected))
                    .thenReturn(List.of());

            List<ComicResolver.ComicStrip> result = resolver.stripWindow(testComic, testDate, requested, requested);

            assertThat(result).isEmpty();
        }

        @Test
        void returnsCenterOnlyWhenBeforeAndAfterAreZero() {
            ImageDto img = ImageDto.builder().mimeType("image/png").build();
            when(stripQueries.getStripWindow(1, testDate, 0, 0))
                    .thenReturn(List.of(ComicNavigationResult.found(img, testDate.minusDays(1), testDate.plusDays(1))));

            List<ComicResolver.ComicStrip> result = resolver.stripWindow(testComic, testDate, 0, 0);

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().available()).isTrue();
        }

        @Test
        void returnFewerStripsAtBoundary() {
            ImageDto img = ImageDto.builder().mimeType("image/png").build();
            // Only center + 1 after (no before available)
            when(stripQueries.getStripWindow(1, testDate, 5, 5))
                    .thenReturn(List.of(
                            ComicNavigationResult.found(img, null, testDate.plusDays(1)),
                            ComicNavigationResult.found(img, testDate, null)));

            List<ComicResolver.ComicStrip> result = resolver.stripWindow(testComic, testDate, 5, 5);

            assertThat(result).hasSize(2);
        }
    }

    // =========================================================================
    // strips (batch date fetch)
    // =========================================================================

    @Nested
    class StripsTests {

        private void givenStrips(Function<LocalDate, ComicNavigationResult> byDate) {
            when(stripQueries.getStripsWithNavigation(any())).thenAnswer(inv -> inv.<Set<StripLoaderKey>>getArgument(0).stream()
                    .collect(Collectors.toMap(Function.identity(), key -> byDate.apply(((DateStripKey) key).date()))));
        }

        private List<ComicResolver.ComicStrip> strips(List<LocalDate> dates) {
            DataLoader<StripLoaderKey, ComicNavigationResult> loader = DataLoaderFactory.newMappedDataLoader(
                    keys -> CompletableFuture.completedFuture(stripQueries.getStripsWithNavigation(keys)));
            CompletableFuture<List<ComicResolver.ComicStrip>> strips = resolver.strips(testComic, dates, loader);
            loader.dispatch();
            return strips.join();
        }

        @Test
        void returnsStripsForRequestedDates() {
            LocalDate date1 = testDate;
            LocalDate date2 = testDate.plusDays(1);
            ImageDto img = ImageDto.builder().mimeType("image/png").build();

            givenStrips(date -> ComicNavigationResult.found(img, null, null));

            List<ComicResolver.ComicStrip> result = strips(List.of(date1, date2));

            assertThat(result).hasSize(2);
            assertThat(result).allMatch(ComicResolver.ComicStrip::available);
        }

        @Test
        void returnsEmptyForEmptyDateList() {
            List<ComicResolver.ComicStrip> result = strips(List.of());

            assertThat(result).isEmpty();
        }

        @Test
        void handlesDuplicateDates() {
            ImageDto img = ImageDto.builder().mimeType("image/png").build();
            givenStrips(date -> ComicNavigationResult.found(img, null, null));

            List<ComicResolver.ComicStrip> result = strips(List.of(testDate, testDate));

            assertThat(result).hasSize(2);
        }

        @ParameterizedTest
        @CsvSource({"25, 25", "30, 30", "31, 30"})
        void capsListSizeCorrectly(int requested, int expected) {
            List<LocalDate> dates = IntStream.range(0, requested)
                    .mapToObj(testDate::plusDays)
                    .toList();

            givenStrips(date -> ComicNavigationResult.found(ImageDto.builder().mimeType("image/png").build(), null, null));

            List<ComicResolver.ComicStrip> result = strips(dates);

            assertThat(result).hasSize(expected);
        }

        @Test
        void handlesUnavailableDates() {
            givenStrips(date -> ComicNavigationResult.notFound("NOT_AVAILABLE", date, null, null));

            List<ComicResolver.ComicStrip> result = strips(List.of(testDate));

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().available()).isFalse();
        }
    }

    // =========================================================================
    // Visibility
    // =========================================================================

    @Nested
    class VisibilityTests {

        private final Comic hidden = Comic.builder().id(2).name("Hidden Comic").enabled(false).active(true).build();
        private final Comic inactive = Comic.builder().id(3).name("Inactive Comic").enabled(true).active(false).build();

        @Test
        void comicsLeavesOutHiddenComicsForReaders() {
            signInAs("USER");
            when(comicRecords.getAllComics()).thenReturn(List.of(testComic, hidden));

            ComicResolver.ComicConnection result = resolver.comics(null, null, null, true, 20, null);

            assertThat(result.edges()).extracting(edge -> edge.node().getId()).containsExactly(1);
        }

        @Test
        void comicsIncludesHiddenComicsForAdminsWhoAsk() {
            signInAs("ADMIN");
            when(comicRecords.getAllComics()).thenReturn(List.of(testComic, hidden));

            assertThat(resolver.comics(null, null, null, true, 20, null).totalCount()).isEqualTo(2);
            assertThat(resolver.comics(null, null, null, false, 20, null).totalCount()).isEqualTo(1);
        }

        @Test
        void comicsFiltersOnActive() {
            when(comicRecords.getAllComics()).thenReturn(List.of(testComic, inactive));

            assertThat(resolver.comics(null, false, null, null, 20, null).edges())
                    .extracting(edge -> edge.node().getId()).containsExactly(3);
            assertThat(resolver.comics(null, true, null, null, 20, null).edges())
                    .extracting(edge -> edge.node().getId()).containsExactly(1);
        }

        @Test
        void comicReturnsNullForHiddenComicUnlessAdmin() {
            when(comicRecords.getComic(2)).thenReturn(Optional.of(hidden));

            signInAs("OPERATOR");
            assertThat(resolver.comic(2)).isNull();

            signInAs("ADMIN");
            assertThat(resolver.comic(2)).isEqualTo(hidden);
        }

        @Test
        void searchLeavesOutHiddenComics() {
            signInAs("USER");
            when(comicRecords.getAllComics()).thenReturn(List.of(testComic, hidden));

            assertThat(resolver.search("comic", 20).comics()).containsExactly(testComic);
        }
    }
}
