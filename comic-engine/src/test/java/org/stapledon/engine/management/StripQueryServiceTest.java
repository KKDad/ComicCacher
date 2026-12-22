package org.stapledon.engine.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.stapledon.engine.management.TestComics.NO_CACHE;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ComicNavigationResult;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.dto.StripLoaderKey.BoundaryStripKey;
import org.stapledon.common.dto.StripLoaderKey;

@ExtendWith(MockitoExtension.class)
class StripQueryServiceTest {

    @Mock
    private ComicStorageFacade storageFacade;

    @Mock
    private ComicConfigurationService configFacade;

    private ComicRecordService comics;
    private StripQueryService service;
    private ComicItem testComic;

    @BeforeEach
    void setUp() {
        testComic = TestComics.comic();
        when(configFacade.loadComicConfig()).thenReturn(TestComics.config(testComic));
        // Report an avatar for the test comic so refreshComicList() doesn't flag avatarAvailable as stale
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(true);
        comics = new ComicRecordService(storageFacade, configFacade, NO_CACHE);
        service = new StripQueryService(comics, storageFacade);
    }

    @Test
    void shouldGetTheFirstStrip() {
        // Arrange
        LocalDate oldestDate = LocalDate.now().minusDays(30);
        ImageDto imageDto = new ImageDto();

        when(storageFacade.getOldestDateWithComic(any(ComicIdentifier.class))).thenReturn(Optional.of(oldestDate));
        when(storageFacade.getComicStripInfo(any(ComicIdentifier.class), eq(oldestDate))).thenReturn(Optional.of(imageDto));

        // Act
        StripLoaderKey key = BoundaryStripKey.first(1, "Test Comic");
        ComicNavigationResult result = service.getComicStripsWithNavigation(Set.of(key)).get(key);

        // Assert
        assertThat(result.isFound()).isTrue();
        assertThat(result.getImage()).isNotNull();
        assertThat(result.getImage()).isEqualTo(imageDto);
    }

    @Test
    void shouldGetTheLastStrip() {
        // Arrange
        LocalDate newestDate = LocalDate.now();
        ImageDto imageDto = new ImageDto();

        when(storageFacade.getNewestDateWithComic(any(ComicIdentifier.class))).thenReturn(Optional.of(newestDate));
        when(storageFacade.getComicStripInfo(any(ComicIdentifier.class), eq(newestDate))).thenReturn(Optional.of(imageDto));

        // Act
        StripLoaderKey key = BoundaryStripKey.last(1, "Test Comic");
        ComicNavigationResult result = service.getComicStripsWithNavigation(Set.of(key)).get(key);

        // Assert
        assertThat(result.isFound()).isTrue();
        assertThat(result.getImage()).isNotNull();
        assertThat(result.getImage()).isEqualTo(imageDto);
    }

    @Test
    void shouldGetComicStripOnDate() {
        // Arrange
        LocalDate date = LocalDate.now();
        ImageDto imageDto = new ImageDto();

        when(storageFacade.getComicStrip(any(ComicIdentifier.class), eq(date))).thenReturn(Optional.of(imageDto));

        // Act
        Optional<ImageDto> result = service.getComicStripOnDate(1, date);

        // Assert
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get()).isEqualTo(imageDto);
    }

    @Test
    void shouldGetNewestDateWithComic() {
        // Arrange
        LocalDate newest = LocalDate.now();
        when(storageFacade.getNewestDateWithComic(any(ComicIdentifier.class))).thenReturn(Optional.of(newest));

        // Act
        Optional<LocalDate> result = service.getNewestDateWithComic(1);

        // Assert
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get()).isEqualTo(newest);
    }

    @Test
    void shouldGetOldestDateWithComic() {
        // Arrange
        LocalDate oldest = LocalDate.now().minusDays(30);
        when(storageFacade.getOldestDateWithComic(any(ComicIdentifier.class))).thenReturn(Optional.of(oldest));

        // Act
        Optional<LocalDate> result = service.getOldestDateWithComic(1);

        // Assert
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get()).isEqualTo(oldest);
    }

    @Test
    void shouldGetStripWindowCenteredOnDate() {
        // Arrange: center date with one before and one after
        LocalDate center = LocalDate.of(2026, 3, 15);
        LocalDate before = center.minusDays(1);
        LocalDate after = center.plusDays(1);
        ImageDto img = ImageDto.builder().mimeType("image/png").build();
        ComicIdentifier id = ComicIdentifier.from(testComic);

        when(storageFacade.getPreviousDateWithComic(id, center)).thenReturn(Optional.of(before));
        when(storageFacade.getNextDateWithComic(id, center)).thenReturn(Optional.of(after));

        // Navigation for each date
        when(storageFacade.getComicStripInfo(id, before)).thenReturn(Optional.of(img));
        when(storageFacade.getPreviousDateWithComic(id, before)).thenReturn(Optional.empty());
        when(storageFacade.getNextDateWithComic(id, before)).thenReturn(Optional.of(center));

        when(storageFacade.getComicStripInfo(id, center)).thenReturn(Optional.of(img));
        when(storageFacade.getNextDateWithComic(id, after)).thenReturn(Optional.empty());

        when(storageFacade.getComicStripInfo(id, after)).thenReturn(Optional.of(img));
        when(storageFacade.getPreviousDateWithComic(id, after)).thenReturn(Optional.of(center));

        // Act
        List<ComicNavigationResult> results = service.getStripWindow(1, center, 1, 1);

        // Assert
        assertThat(results).hasSize(3);
        assertThat(results.get(0).isFound()).isTrue();
        assertThat(results.get(1).isFound()).isTrue();
        assertThat(results.get(2).isFound()).isTrue();
    }

    @Test
    void shouldGetStripWindowAtBoundary() {
        // Arrange: center date is the oldest — no "before" dates
        LocalDate center = LocalDate.of(2026, 3, 15);
        LocalDate after = center.plusDays(1);
        ImageDto img = ImageDto.builder().mimeType("image/png").build();
        ComicIdentifier id = ComicIdentifier.from(testComic);

        when(storageFacade.getPreviousDateWithComic(id, center)).thenReturn(Optional.empty());
        when(storageFacade.getNextDateWithComic(id, center)).thenReturn(Optional.of(after));

        when(storageFacade.getComicStripInfo(id, center)).thenReturn(Optional.of(img));
        when(storageFacade.getNextDateWithComic(id, after)).thenReturn(Optional.empty());

        when(storageFacade.getComicStripInfo(id, after)).thenReturn(Optional.of(img));
        when(storageFacade.getPreviousDateWithComic(id, after)).thenReturn(Optional.of(center));

        // Act — request 3 before but only center + after available
        List<ComicNavigationResult> results = service.getStripWindow(1, center, 3, 3);

        // Assert
        assertThat(results).hasSize(2);
    }

    @Test
    void shouldGetStripWindowCenterOnlyWhenBeforeAndAfterAreZero() {
        LocalDate center = LocalDate.of(2026, 3, 15);
        ImageDto img = ImageDto.builder().mimeType("image/png").build();
        ComicIdentifier id = ComicIdentifier.from(testComic);

        when(storageFacade.getComicStripInfo(id, center)).thenReturn(Optional.of(img));
        when(storageFacade.getPreviousDateWithComic(id, center)).thenReturn(Optional.empty());
        when(storageFacade.getNextDateWithComic(id, center)).thenReturn(Optional.empty());

        List<ComicNavigationResult> results = service.getStripWindow(1, center, 0, 0);

        assertThat(results).hasSize(1);
        assertThat(results.getFirst().isFound()).isTrue();
    }

    @Test
    void shouldHandleAsymmetricStripWindow() {
        // Many dates available before, none after
        LocalDate center = LocalDate.of(2026, 3, 15);
        LocalDate before1 = center.minusDays(1);
        LocalDate before2 = center.minusDays(2);
        ImageDto img = ImageDto.builder().mimeType("image/png").build();
        ComicIdentifier id = ComicIdentifier.from(testComic);

        when(storageFacade.getPreviousDateWithComic(id, center)).thenReturn(Optional.of(before1));
        when(storageFacade.getPreviousDateWithComic(id, before1)).thenReturn(Optional.of(before2));
        when(storageFacade.getPreviousDateWithComic(id, before2)).thenReturn(Optional.empty());
        when(storageFacade.getNextDateWithComic(id, center)).thenReturn(Optional.empty());

        when(storageFacade.getComicStripInfo(id, before2)).thenReturn(Optional.of(img));
        when(storageFacade.getNextDateWithComic(id, before2)).thenReturn(Optional.of(before1));

        when(storageFacade.getComicStripInfo(id, before1)).thenReturn(Optional.of(img));
        when(storageFacade.getNextDateWithComic(id, before1)).thenReturn(Optional.of(center));
        when(storageFacade.getPreviousDateWithComic(id, before1)).thenReturn(Optional.of(before2));

        when(storageFacade.getComicStripInfo(id, center)).thenReturn(Optional.of(img));

        List<ComicNavigationResult> results = service.getStripWindow(1, center, 5, 5);

        assertThat(results).hasSize(3);
    }

    @Test
    void shouldReturnEmptyStripWindowForUnknownComic() {
        List<ComicNavigationResult> results = service.getStripWindow(999, LocalDate.now(), 5, 5);

        assertThat(results).isEmpty();
    }

    @Test
    void shouldGetRandomDateForComic() {
        // Arrange
        List<LocalDate> dates = List.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 3, 1));
        when(storageFacade.getAvailableDates(ComicIdentifier.from(testComic))).thenReturn(dates);

        // Act
        Optional<LocalDate> result = service.getRandomDate(1);

        // Assert
        assertThat(result).isPresent();
        assertThat(dates).contains(result.get());
    }

    @Test
    void shouldReturnEmptyRandomDateForEmptyComic() {
        when(storageFacade.getAvailableDates(ComicIdentifier.from(testComic))).thenReturn(List.of());

        Optional<LocalDate> result = service.getRandomDate(1);

        assertThat(result).isEmpty();
    }

    @Test
    void shouldReturnEmptyRandomDateForUnknownComic() {
        Optional<LocalDate> result = service.getRandomDate(999);

        assertThat(result).isEmpty();
    }

    @Test
    void shouldReturnSingleDateWhenOnlyOneAvailable() {
        LocalDate onlyDate = LocalDate.of(2026, 6, 1);
        when(storageFacade.getAvailableDates(ComicIdentifier.from(testComic))).thenReturn(List.of(onlyDate));

        Optional<LocalDate> result = service.getRandomDate(1);

        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(onlyDate);
    }
}
