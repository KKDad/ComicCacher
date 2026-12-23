package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.batch.BackfillTask.StripBackfillTask;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.management.StripDownloadService;
import org.stapledon.engine.source.BackfillMode;
import org.stapledon.engine.source.ComicSource;
import org.stapledon.engine.source.SourceRegistry;
import org.stapledon.engine.storage.StripNumberIndexService;

@ExtendWith(MockitoExtension.class)
class ComicBackfillServiceTest {

    @Mock
    private ComicRecordService comicRecords;
    @Mock
    private StripDownloadService stripDownloads;

    @Mock
    private ComicStorageFacade storageFacade;

    @Mock
    private BackfillConfigurationService configService;

    @Mock
    private DownloaderFacade downloaderFacade;

    @Mock
    private StripNumberIndexService stripNumberIndexService;

    @Mock
    private BackfillStateService backfillState;

    @Mock
    private SourceRegistry sources;

    private ComicBackfillService service;

    private static final int MAX_CONSECUTIVE_FAILURES = 14;
    private static final int DEFAULT_MAX_PER_RUN = 100;
    private static final int RECENT_DAYS = 7;
    private static final int DEFAULT_MAX_DAYS_BACK = 365;

    @BeforeEach
    void setUp() {
        service = service(Clock.systemDefaultZone());
    }

    private ComicBackfillService service(Clock clock) {
        StoredStripMemory storedStrips = new StoredStripMemory(storageFacade, configService, clock);
        MissingDates missingDates = new MissingDates(configService, backfillState, downloaderFacade, storedStrips, clock);
        BackfillCandidates candidates = new BackfillCandidates(comicRecords, configService, sources, backfillState);
        HistoryBackfillStrategy history = new HistoryBackfillStrategy(configService, backfillState, downloaderFacade, missingDates,
                new NumberedStrips(stripDownloads, stripNumberIndexService), storedStrips);
        WindowBackfillStrategy window = new WindowBackfillStrategy(candidates, configService, backfillState, missingDates);
        return new ComicBackfillService(candidates, configService, backfillState, downloaderFacade, history, storedStrips, stripDownloads, window);
    }

    @Test
    void findMissingStrips_withNoComics_returnsEmptyList() {
        when(comicRecords.getAllComics()).thenReturn(List.of());

        List<BackfillTask> result = service.findMissingStrips(null, null);

        assertThat(result.isEmpty()).isTrue();
        verify(comicRecords).getAllComics();
        verifyNoInteractions(storageFacade);
    }

    @Test
    void findMissingStrips_withInactiveComic_skipsComic() {
        Comic comic = createComic(1, "Inactive Comic", false);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        List<BackfillTask> result = service.findMissingStrips(null, null);

        assertThat(result.isEmpty()).isTrue();
        verifyNoInteractions(storageFacade);
    }

    @Test
    void findMissingStrips_withComicWithNoSource_skipsComic() {
        Comic comic = createComic(1, "No Source Comic", true);
        comic.setSource(null);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        List<BackfillTask> result = service.findMissingStrips(null, null);

        assertThat(result.isEmpty()).isTrue();
        verifyNoInteractions(storageFacade);
    }

    @Test
    void findMissingStrips_withDisabledSource_skipsComic() {
        Comic comic = createComic(1, "Disabled Source Comic", true);
        comic.setSource("disabled-source");
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(configService.isSourceEnabled("disabled-source")).thenReturn(false);

        List<BackfillTask> result = service.findMissingStrips(null, null);

        assertThat(result.isEmpty()).isTrue();
        verifyNoInteractions(storageFacade);
    }

    @Test
    void findMissingStrips_withAllStripsExisting_returnsEmptyList() {
        datesAreScanned();
        Comic comic = createComic(1, "Complete Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        // Mock all strips as existing
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(true);

        List<BackfillTask> result = service.findMissingStrips(null, null);

        assertThat(result.isEmpty()).isTrue();
    }

    @Test
    void repeatedScans_doNotRecheckStripsAlreadySeenCached() {
        datesAreScanned();
        when(configService.isRememberCachedStrips()).thenReturn(true);
        Comic comic = createComic(1, "Complete Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(true);

        assertThat(service.hasMissingStrips(null)).isFalse();
        clearInvocations(storageFacade);

        assertThat(service.hasMissingStrips(null)).isFalse();
        assertThat(service.findMissingStrips(null, null)).isEmpty();

        // Only the recent window is rechecked on disk; the older history comes from memory
        verify(storageFacade, times(2 * RECENT_DAYS)).stripExists(any(ComicIdentifier.class), any(LocalDate.class));
    }

    @Test
    void repeatedScans_withMemoryOff_checkEveryDateOnDisk() {
        datesAreScanned();
        Comic comic = createComic(1, "Complete Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(true);

        service.hasMissingStrips(null);
        int firstScanChecks = mockingDetails(storageFacade).getInvocations().size();
        service.hasMissingStrips(null);

        assertThat(mockingDetails(storageFacade).getInvocations()).hasSize(2 * firstScanChecks);
    }

    @Test
    void repeatedScans_noticeARememberedStripThatWentMissing() {
        datesAreScanned();
        when(configService.isRememberCachedStrips()).thenReturn(true);
        Comic comic = createComic(1, "Comic", true);
        LocalDate yesterday = LocalDate.now().minusDays(1);
        AtomicBoolean deleted = new AtomicBoolean();
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class)))
                .thenAnswer(invocation -> !(deleted.get() && invocation.getArgument(1).equals(yesterday)));

        assertThat(service.hasMissingStrips(null)).isFalse();
        deleted.set(true);

        List<BackfillTask> tasks = service.findMissingStrips(null, null);

        assertThat(tasks).containsExactly(new DateBackfillTask(comic, yesterday));
    }

    @Test
    void repeatedScans_recheckMissingStrips() {
        datesAreScanned();
        Comic comic = createComic(1, "Partial Comic", true);
        LocalDate yesterday = LocalDate.now().minusDays(1);
        AtomicBoolean saved = new AtomicBoolean();
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class)))
                .thenAnswer(invocation -> saved.get() || !invocation.getArgument(1).equals(yesterday));

        when(configService.isRememberCachedStrips()).thenReturn(true);
        assertThat(service.hasMissingStrips(null)).isTrue();
        // Another job saves the strip between scans
        saved.set(true);

        assertThat(service.hasMissingStrips(null)).isFalse();
        verify(storageFacade, times(2)).stripExists(any(ComicIdentifier.class), eq(yesterday));
    }

    @Test
    void findMissingStrips_withSomeMissingStrips_returnsMissingDates() {
        datesAreScanned();
        Comic comic = createComic(1, "Partial Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        LocalDate today = LocalDate.now();
        LocalDate missingDate1 = today.minusDays(1);
        LocalDate missingDate2 = today.minusDays(3);

        // Mock specific dates as missing
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenAnswer(invocation -> {
            LocalDate date = invocation.getArgument(1);
            return !date.equals(missingDate1) && !date.equals(missingDate2);
        });

        List<BackfillTask> result = service.findMissingStrips(null, null);

        assertThat(result.isEmpty()).isFalse();
        assertThat(result.stream()
                .filter(DateBackfillTask.class::isInstance)
                .map(DateBackfillTask.class::cast)
                .anyMatch(t -> t.date().equals(missingDate1))).isTrue();
        assertThat(result.stream()
                .filter(DateBackfillTask.class::isInstance)
                .map(DateBackfillTask.class::cast)
                .anyMatch(t -> t.date().equals(missingDate2))).isTrue();
    }

    @Test
    void findMissingStrips_stopsAfterMaxConsecutiveFailures() {
        datesAreScanned();
        Comic comic = createComic(1, "Old Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        // Mock all strips as missing (comic doesn't exist this far back)
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<BackfillTask> result = service.findMissingStrips(null, null);

        // The recent window is always filled; the history walk stops after MAX_CONSECUTIVE_FAILURES missing strips
        assertThat(result).hasSize(RECENT_DAYS + MAX_CONSECUTIVE_FAILURES);
    }

    @Test
    void findMissingStrips_resetsConsecutiveCounterWhenStripFound() {
        datesAreScanned();
        Comic comic = createComic(1, "Spotty Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        // Pattern: several missing, 1 found, repeat
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenAnswer(invocation -> {
            LocalDate date = invocation.getArgument(1);
            int dayOfYear = date.getDayOfYear();
            return dayOfYear % 11 == 0; // Every 11th day exists
        });

        List<BackfillTask> result = service.findMissingStrips(null, null);

        // Should continue past MAX_CONSECUTIVE_FAILURES because counter resets
        assertThat(result.size() > MAX_CONSECUTIVE_FAILURES).isTrue();
    }

    @Test
    void findMissingStrips_respectsPublicationDays() {
        datesAreScanned();
        Comic comic = createComic(1, "Weekday Comic", true);
        comic.setPublicationDays(List.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY));

        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        // Mock all strips as missing
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<BackfillTask> result = service.findMissingStrips(null, null);

        // Verify no weekend dates are included
        for (BackfillTask task : result) {
            DateBackfillTask dateTask = (DateBackfillTask) task;
            DayOfWeek dayOfWeek = dateTask.date().getDayOfWeek();
            assertThat(dayOfWeek).isNotEqualTo(DayOfWeek.SATURDAY);
            assertThat(dayOfWeek).isNotEqualTo(DayOfWeek.SUNDAY);
        }
    }

    @Test
    void findMissingStrips_doesNotScanFutureDates() {
        datesAreScanned();
        Comic comic = createComic(1, "Current Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        // Mock all strips as missing
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<BackfillTask> result = service.findMissingStrips(null, null);

        LocalDate today = LocalDate.now();

        // Verify no future dates are included
        for (BackfillTask task : result) {
            DateBackfillTask dateTask = (DateBackfillTask) task;
            assertThat(dateTask.date().isAfter(today)).as("Should not scan future dates: " + dateTask.date()).isFalse();
        }
    }

    @Test
    void findMissingStrips_withMultipleComics_processesAll() {
        datesAreScanned();
        Comic comic1 = createComic(1, "Comic One", true);
        Comic comic2 = createComic(2, "Comic Two", true);

        when(comicRecords.getAllComics()).thenReturn(List.of(comic1, comic2));

        LocalDate missingDate = LocalDate.now().minusDays(5);

        // Mock first date as missing for both comics, all others exist
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenAnswer(invocation -> !invocation.getArgument(1).equals(missingDate));

        List<BackfillTask> result = service.findMissingStrips(null, null);

        // Should have tasks for both comics
        assertThat(result.stream()
                .filter(DateBackfillTask.class::isInstance)
                .map(DateBackfillTask.class::cast)
                .filter(t -> t.date().equals(missingDate)).count()).isEqualTo(2);
    }

    @Test
    void findMissingStrips_respectsMaxDaysBack() {
        LocalDate earliestAllowed = LocalDate.now().minusDays(30);
        datesAreScannedBackTo(earliestAllowed);
        Comic comic = createComic(1, "Test Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        // Mock all strips as missing
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<BackfillTask> result = service.findMissingStrips(null, null);

        // Verify no dates before earliest allowed
        for (BackfillTask task : result) {
            DateBackfillTask dateTask = (DateBackfillTask) task;
            assertThat(dateTask.date().isBefore(earliestAllowed)).as("Should not scan before earliest allowed date: " + dateTask.date()).isFalse();
        }
    }

    @Test
    void findMissingStrips_respectsMaxPerRun() {
        datesAreScanned();
        Comic comic = createComic(1, "Test Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        // Set max per run to 5
        when(configService.getMaxPerRunForSource("test-source")).thenReturn(5);

        // Mock all strips as missing
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<BackfillTask> result = service.findMissingStrips(null, null);

        // Should be limited to 5 tasks
        assertThat(result.size()).isLessThanOrEqualTo(5);
    }

    @Test
    void findMissingStrips_respectsComicOldestDate() {
        datesAreScanned();
        Comic comic = createComic(1, "Newer Comic", true);
        LocalDate comicOldest = LocalDate.now().minusDays(10);
        comic.setOldest(comicOldest);

        when(comicRecords.getAllComics()).thenReturn(List.of(comic));

        // Mock all strips as missing
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<BackfillTask> result = service.findMissingStrips(null, null);

        // Verify no dates before comic's oldest date
        for (BackfillTask task : result) {
            DateBackfillTask dateTask = (DateBackfillTask) task;
            assertThat(dateTask.date().isBefore(comicOldest)).as("Should not scan before comic's oldest date: " + dateTask.date()).isFalse();
        }
    }

    @Test
    void findMissingStrips_recentGapsInEveryComicComeBeforeOlderGaps() {
        datesAreScanned();
        // "Aardvark" has lots of old gaps; "Zebra" only misses yesterday. With a budget of 3, Zebra's recent gap must still be picked.
        Comic early = createComic(1, "Aardvark", true);
        Comic late = createComic(2, "Zebra", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(early, late));
        when(configService.getMaxPerRunForSource("test-source")).thenReturn(3);

        LocalDate yesterday = LocalDate.now().minusDays(1);
        LocalDate oldestRecent = LocalDate.now().minusDays(RECENT_DAYS - 1L);
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenAnswer(invocation -> {
            ComicIdentifier id = invocation.getArgument(0);
            LocalDate date = invocation.getArgument(1);
            if (id.getId() == 1) {
                return !date.isBefore(oldestRecent); // recent days all present, everything older missing
            }
            return !date.equals(yesterday);
        });

        List<BackfillTask> result = service.findMissingStrips(null, null);

        assertThat(result).hasSize(3);
        assertThat(result.get(0)).isEqualTo(new DateBackfillTask(late, yesterday));
        assertThat(result.subList(1, 3)).allMatch(t -> t.comic().equals(early));
    }

    @Test
    void findMissingStrips_startsFromTodayInTheBatchTimezone() {
        datesAreScanned();
        // 22:00 in Toronto on the 28th is already the 29th in UTC; the 29th's strip doesn't exist yet
        Clock clock = Clock.fixed(Instant.parse("2026-09-29T02:00:00Z"), ZoneId.of("America/Toronto"));
        ComicBackfillService torontoService = service(clock);
        Comic comic = createComic(1, "One", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(configService.getMaxPerRunForSource("test-source")).thenReturn(1);
        when(configService.getEarliestAllowedDate("test-source", LocalDate.of(2026, 9, 28))).thenReturn(LocalDate.of(2026, 9, 1));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        assertThat(torontoService.findMissingStrips(null, null)).containsExactly(new DateBackfillTask(comic, LocalDate.of(2026, 9, 28)));
    }

    @Test
    void findMissingStrips_recentPassGoesNewestDateFirstAcrossComics() {
        datesAreScanned();
        Comic one = createComic(1, "One", true);
        Comic two = createComic(2, "Two", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(one, two));
        when(configService.getMaxPerRunForSource("test-source")).thenReturn(4);
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        LocalDate today = LocalDate.now();
        List<BackfillTask> result = service.findMissingStrips(null, null);

        assertThat(result).containsExactly(
                new DateBackfillTask(one, today), new DateBackfillTask(two, today),
                new DateBackfillTask(one, today.minusDays(1)), new DateBackfillTask(two, today.minusDays(1)));
    }

    @Test
    void findMissingStrips_historyPassIsRoundRobin() {
        datesAreScanned();
        Comic one = createComic(1, "One", true);
        Comic two = createComic(2, "Two", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(one, two));
        when(configService.getMaxPerRunForSource("test-source")).thenReturn(4);

        LocalDate oldestRecent = LocalDate.now().minusDays(RECENT_DAYS - 1L);
        // Recent window complete; every older date missing for both comics
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class)))
                .thenAnswer(invocation -> !((LocalDate) invocation.getArgument(1)).isBefore(oldestRecent));

        List<BackfillTask> result = service.findMissingStrips(null, null);

        LocalDate first = oldestRecent.minusDays(1);
        assertThat(result).containsExactly(
                new DateBackfillTask(one, first), new DateBackfillTask(two, first),
                new DateBackfillTask(one, first.minusDays(1)), new DateBackfillTask(two, first.minusDays(1)));
    }

    @Test
    void findMissingStrips_skipsGivenUpDates() {
        datesAreScanned();
        Comic comic = createComic(1, "Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        LocalDate yesterday = LocalDate.now().minusDays(1);
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class)))
                .thenAnswer(invocation -> !invocation.getArgument(1).equals(yesterday));
        when(backfillState.isGivenUp(comic, yesterday)).thenReturn(true);

        assertThat(service.findMissingStrips(null, null)).isEmpty();
    }

    @Test
    void findMissingStrips_stopsAtLearnedHorizon() {
        datesAreScanned();
        Comic comic = createComic(1, "Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        LocalDate horizon = LocalDate.now().minusDays(10);
        when(backfillState.horizonFloor(comic)).thenReturn(Optional.of(horizon));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<BackfillTask> result = service.findMissingStrips(null, null);

        assertThat(result).isNotEmpty();
        assertThat(result).allMatch(t -> ((DateBackfillTask) t).date().isAfter(horizon));
    }

    @Test
    void findMissingStrips_respectsDailyCeiling() {
        datesAreScanned();
        Comic comic = createComic(1, "Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(configService.getMaxPerDayForSource("test-source")).thenReturn(10);
        when(backfillState.attemptsToday("test-source")).thenReturn(8);
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        assertThat(service.findMissingStrips(null, null)).hasSize(2);
    }

    @Test
    void findMissingStrips_dailyCeilingReachedSkipsSource() {
        sourceIsEnabled();
        Comic comic = createComic(1, "Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(configService.getMaxPerDayForSource("test-source")).thenReturn(10);
        when(backfillState.attemptsToday("test-source")).thenReturn(10);

        assertThat(service.findMissingStrips(null, null)).isEmpty();
        verifyNoInteractions(storageFacade);
    }

    @Test
    void hasMissingStrips_trueWhenAnythingIsMissing() {
        datesAreScanned();
        Comic comic = createComic(1, "Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        assertThat(service.hasMissingStrips(null)).isTrue();
    }

    @Test
    void hasMissingStrips_falseWhenNothingIsMissing() {
        datesAreScanned();
        Comic comic = createComic(1, "Comic", true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(true);

        assertThat(service.hasMissingStrips(null)).isFalse();
    }

    @Test
    void hasMissingStrips_neverDiscoversIndexedComicsOverTheNetwork() {
        sourceIsEnabled();
        Comic comic = createComic(1, "Indexed", true);
        comic.setSource("freefall");
        comic.setLastStripNumber(null);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(downloaderFacade.isIndexedSource("freefall")).thenReturn(true);

        assertThat(service.hasMissingStrips(null)).isFalse();
        verify(stripDownloads, never()).downloadLatestStrip(any());
    }

    @Test
    void findMissingStrips_withComicFilter_scansOnlyThatComic() {
        datesAreScanned();
        Comic first = createComic(1, "First", true);
        Comic second = createComic(2, "Second", true);
        second.setSourceIdentifier("second");
        when(comicRecords.getAllComics()).thenReturn(List.of(first, second));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<BackfillTask> tasks = service.findMissingStrips(null, 2);

        assertThat(tasks).isNotEmpty().allMatch(task -> task.comic().getId() == 2);
    }

    @Test
    void findMissingStrips_knownStartDateLetsBackfillReachPastTheOldestStoredStrip() {
        datesAreScanned();
        LocalDate today = LocalDate.now();
        Comic comic = createComic(1, "Started", true);
        comic.setOldest(today.minusDays(10));
        comic.setSourceStartDate(today.minusDays(20));
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<LocalDate> dates = service.findMissingStrips(null, null).stream().map(task -> ((DateBackfillTask) task).date()).toList();

        assertThat(dates).contains(today.minusDays(20)).noneMatch(date -> date.isBefore(today.minusDays(20)));
    }

    @Test
    void findMissingStrips_withoutAStartDateStopsAtTheOldestStoredStrip() {
        datesAreScanned();
        LocalDate today = LocalDate.now();
        Comic comic = createComic(1, "Unstarted", true);
        comic.setOldest(today.minusDays(10));
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(storageFacade.stripExists(any(ComicIdentifier.class), any(LocalDate.class))).thenReturn(false);

        List<LocalDate> dates = service.findMissingStrips(null, null).stream().map(task -> ((DateBackfillTask) task).date()).toList();

        assertThat(dates).contains(today.minusDays(10)).noneMatch(date -> date.isBefore(today.minusDays(10)));
    }

    @Test
    void findMissingStrips_walksPastNumberedStripsItHasGivenUpOn() {
        sourceIsEnabled();
        when(configService.getMaxPerRunForSource("freefall")).thenReturn(DEFAULT_MAX_PER_RUN);
        Comic comic = createComic(1, "Indexed", true);
        comic.setSource("freefall");
        comic.setLastStripNumber(10);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(downloaderFacade.isIndexedSource("freefall")).thenReturn(true);
        when(stripNumberIndexService.isReadable(1, "Indexed")).thenReturn(true);
        when(stripNumberIndexService.getDownloadedStripNumbers(1, "Indexed")).thenReturn(Set.of(10));
        when(backfillState.isStripGivenUp(eq(comic), anyInt())).thenAnswer(invocation -> invocation.<Integer>getArgument(1) >= 7);

        List<Integer> numbers = service.findMissingStrips(null, null).stream().map(task -> ((StripBackfillTask) task).stripNumber()).toList();

        assertThat(numbers).containsExactly(6, 5, 4, 3, 2, 1);
    }

    @Test
    void findMissingStrips_ofAWindowSourceStopAtItsWindow() {
        sourceIsEnabled();
        Comic comic = createComic(1, "Windowed", true);
        comic.setSourceStartDate(LocalDate.of(1978, 6, 19));
        sourceOf(BackfillMode.WINDOW, false);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        LocalDate today = LocalDate.now();
        when(configService.getEarliestAllowedDate("test-source", today)).thenReturn(today.minusDays(13));

        List<BackfillTask> tasks = service.findMissingStrips(null, null);

        assertThat(tasks).hasSize(14).startsWith(new DateBackfillTask(comic, today)).endsWith(new DateBackfillTask(comic, today.minusDays(13)));
        verify(backfillState, never()).horizonFloor(any());
    }

    @Test
    void findMissingStrips_passesOverStripsStillHeldBack() throws IOException {
        earlyAccessComic();
        LocalDate today = LocalDate.now();
        when(downloaderFacade.isHeldBack(eq("test-source"), any())).thenAnswer(inv -> inv.<LocalDate>getArgument(1).isAfter(today.minusDays(3)));

        List<BackfillTask> tasks = service.findMissingStrips(null, null);

        // Nothing is asked about the dates every strip is free by
        assertThat(tasks).extracting(BackfillTask::target).containsExactly(
                today.minusDays(3).toString(), today.minusDays(4).toString(), today.minusDays(5).toString(), today.minusDays(6).toString());
        verify(downloaderFacade, times(5)).isHeldBack(eq("test-source"), any());
    }

    @Test
    void findMissingStrips_leavesRecentDatesWhenTheSourceCantSayWhatItHoldsBack() throws IOException {
        earlyAccessComic();
        when(downloaderFacade.isHeldBack(eq("test-source"), any())).thenThrow(new IOException("HTTP 503"));

        assertThat(service.findMissingStrips(null, null)).isEmpty();

        verify(downloaderFacade).isHeldBack(eq("test-source"), any());
    }

    @Test
    void hasMissingStrips_neverAsksWhatASourceHoldsBack() throws IOException {
        sourceIsEnabled();
        sourceOf(BackfillMode.WINDOW, false);
        when(comicRecords.getAllComics()).thenReturn(List.of(createComic(1, "Early access", true)));
        when(configService.getEarliestAllowedDate("test-source", LocalDate.now())).thenReturn(LocalDate.now().minusDays(6));

        assertThat(service.hasMissingStrips(null)).isTrue();

        verify(downloaderFacade, never()).isHeldBack(any(), any());
    }

    private void earlyAccessComic() {
        sourceIsEnabled();
        sourceOf(BackfillMode.WINDOW, false);
        when(comicRecords.getAllComics()).thenReturn(List.of(createComic(1, "Early access", true)));
        when(configService.getEarliestAllowedDate("test-source", LocalDate.now())).thenReturn(LocalDate.now().minusDays(6));
        when(downloaderFacade.releaseDelayDays("test-source")).thenReturn(5);
    }

    @Test
    void findMissingStrips_asksNothingOfASourceStoppedToday() {
        when(configService.isSourceEnabled("test-source")).thenReturn(true);
        when(comicRecords.getAllComics()).thenReturn(List.of(createComic(1, "Windowed", true)));
        when(backfillState.isStoppedToday("test-source")).thenReturn(true);

        assertThat(service.findMissingStrips(null, null)).isEmpty();
        verifyNoInteractions(storageFacade);
    }

    @ParameterizedTest
    @CsvSource({"false, 7", "true, 0"})
    void findMissingStrips_leavesTheOlderStripsOfAFullArchiveOut(boolean indexed, int expected) {
        sourceIsEnabled();
        Comic comic = createComic(1, "Archived", true);
        comic.setSourceStartDate(LocalDate.of(1995, 9, 3));
        comic.setLastStripNumber(100);
        sourceOf(BackfillMode.HISTORY, true);
        when(configService.isFullArchiveForSource("test-source")).thenReturn(true);
        when(comicRecords.getAllComics()).thenReturn(List.of(comic));
        when(downloaderFacade.isIndexedSource("test-source")).thenReturn(indexed);
        if (!indexed) {
            when(configService.getRecentDaysForSource("test-source")).thenReturn(RECENT_DAYS);
        }

        assertThat(service.findMissingStrips(null, null)).hasSize(expected);
    }

    private void sourceOf(BackfillMode mode, boolean archiveAvailable) {
        ComicSource source = mock(ComicSource.class);
        when(source.archiveAvailable()).thenReturn(archiveAvailable);
        if (!archiveAvailable) {
            when(source.backfillMode()).thenReturn(mode);
        }
        when(sources.find("test-source")).thenReturn(Optional.of(source));
    }

    private void sourceIsEnabled() {
        when(configService.isSourceEnabled(anyString())).thenReturn(true);
        when(configService.getMaxPerRunForSource(anyString())).thenReturn(DEFAULT_MAX_PER_RUN);
    }

    private void datesAreScanned() {
        datesAreScannedBackTo(LocalDate.now().minusDays(DEFAULT_MAX_DAYS_BACK));
    }

    /**
     * The settings every scan of a date-based source reads.
     */
    private void datesAreScannedBackTo(LocalDate earliestAllowed) {
        sourceIsEnabled();
        when(configService.getMaxConsecutiveFailures()).thenReturn(MAX_CONSECUTIVE_FAILURES);
        when(configService.getRecentDaysForSource(anyString())).thenReturn(RECENT_DAYS);
        when(configService.getEarliestAllowedDate(anyString(), any(LocalDate.class))).thenReturn(earliestAllowed);
    }

    private Comic createComic(int id, String name, boolean active) {
        Comic comic = new Comic();
        comic.setId(id);
        comic.setName(name);
        comic.setActive(active);
        comic.setSource("test-source");
        comic.setSourceIdentifier("test-identifier");
        return comic;
    }
}
