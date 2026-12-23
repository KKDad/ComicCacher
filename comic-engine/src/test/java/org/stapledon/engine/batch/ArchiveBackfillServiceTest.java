package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.BackfillSourceConfig;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.batch.ArchiveBackfillService.ArchiveProgress;
import org.stapledon.engine.batch.ArchiveBackfillService.ArchiveRunResult;
import org.stapledon.engine.batch.ArchiveBackfillService.ArchiveStatus;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.management.StripDownloadService;
import org.stapledon.engine.source.ComicSource;
import org.stapledon.engine.source.SourceRegistry;
import org.stapledon.engine.promotion.DevInstance;
import org.stapledon.engine.storage.ComicIndexService;
import org.stapledon.engine.storage.StripNumberIndexService;

/**
 * Runs the archive backfill with its real strategy and state on fake sources: one numbered comic and one daily comic.
 */
@ExtendWith(MockitoExtension.class)
class ArchiveBackfillServiceTest {

    private static final ZoneId ZONE = ZoneId.of("America/Toronto");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);
    private static final int RECENT_DAYS = 7;
    private static final String NUMBERED = "xkcd";
    private static final String DAILY = "kevinandkell";

    @TempDir
    private Path tempDir;

    @Mock
    private ComicStorageFacade storageFacade;
    @Mock
    private DownloaderFacade downloaderFacade;
    @Mock
    private SourceRegistry sources;
    @Mock
    private StripDownloadService stripDownloads;

    private final Set<Integer> storedNumbers = ConcurrentHashMap.newKeySet();
    private final Set<LocalDate> storedDates = ConcurrentHashMap.newKeySet();
    private final DevInstance dev = mock(DevInstance.class);
    private final List<Comic> comics = new ArrayList<>();
    private boolean numbersReadable = true;

    // The storage as it is, answering any call: which of these a test needs depends on how far the scan gets
    private final ComicRecordService comicRecords = mock(ComicRecordService.class, call -> call.getMethod().getReturnType() == Optional.class
            ? comics.stream().filter(comic -> comic.getId() == call.<Integer>getArgument(0)).findFirst()
            : List.copyOf(comics));
    private final ComicIndexService dateIndex = mock(ComicIndexService.class, _ -> List.copyOf(new TreeSet<>(storedDates)));
    private final StripNumberIndexService stripNumbers = mock(StripNumberIndexService.class,
            call -> call.getMethod().getReturnType() == boolean.class ? numbersReadable : storedNumbers);

    private int maxPerDay;
    private BackfillStateService state;
    private ArchiveBackfillService service;

    @BeforeEach
    void setUp() {
        startOn(TODAY, 100);
    }

    @Test
    void fetchesEveryStripPassesOverTheOneThatIsMissingAndThenAsksForNothing() {
        Comic comic = numbered(6);
        numberedSourceHasAllBut(4);

        assertThat(service.hasMissingStrips()).isTrue();
        assertThat(service.run(null, null)).isEqualTo(new ArchiveRunResult(6, 5));
        assertThat(state.completedArchive(comic)).isEmpty();

        assertThat(service.run(null, null)).isEqualTo(new ArchiveRunResult(1, 0));
        assertThat(state.completedArchive(comic)).hasValueSatisfying(archive -> assertThat(List.of(archive.getStart(), archive.getThrough())).containsExactly("1", "6"));

        clearInvocations(stripDownloads);
        startOn(TODAY.plusDays(60), 100);
        assertThat(service.hasMissingStrips()).isFalse();
        verifyNoInteractions(stripDownloads);
    }

    @Test
    void continuesWhereTheLastRunStoppedNewestFirst() {
        startOn(TODAY, 2);
        Comic comic = numbered(5);
        numberedSourceHasAllBut(0);

        service.run(null, null);
        assertThat(new TreeSet<>(storedNumbers)).containsExactly(4, 5);
        startOn(TODAY, 2);
        service.run(null, null);

        assertThat(new TreeSet<>(storedNumbers)).containsExactly(2, 3, 4, 5);
        assertThat(state.completedArchive(comic)).isEmpty();
    }

    @Test
    void fetchesStripsMissedSinceTheArchiveWasComplete() {
        Comic comic = numbered(5);
        storedNumbers.addAll(List.of(1, 2, 3, 4, 5));
        assertThat(service.hasMissingStrips()).isFalse();
        numberedSourceHasAllBut(0);

        // The daily download got #8, after two days without
        comic.setLastStripNumber(8);
        storedNumbers.add(8);

        assertThat(service.hasMissingStrips()).isTrue();
        assertThat(service.run(null, null).saved()).isEqualTo(2);
        assertThat(state.completedArchive(comic)).hasValueSatisfying(archive -> assertThat(archive.getThrough()).isEqualTo("8"));
    }

    @Test
    void reopensWhenTheComicStartsEarlier() {
        Comic comic = numbered(5);
        comic.setFirstStripNumber(3);
        storedNumbers.addAll(List.of(3, 4, 5));
        assertThat(service.hasMissingStrips()).isFalse();
        assertThat(state.completedArchive(comic)).isPresent();

        comic.setFirstStripNumber(1);

        assertThat(service.hasMissingStrips()).isTrue();
        assertThat(state.completedArchive(comic)).isEmpty();
    }

    @Test
    void leavesTheRecentDaysOfADailyComicToTheOtherJob() {
        Comic comic = daily(TODAY.minusDays(12));
        dailySourceHasEverything();

        service.run(DAILY, null);

        // 6 to 12 days back; the 7 recent days are ComicBackfillJob's
        assertThat(new TreeSet<>(storedDates)).hasSize(12 - RECENT_DAYS + 1).last().isEqualTo(TODAY.minusDays(RECENT_DAYS));
        assertThat(state.completedArchive(comic)).hasValueSatisfying(archive -> assertThat(archive.getStart()).isEqualTo(TODAY.minusDays(12).toString()));
    }

    @Test
    void asksOnlyForDaysTheComicIsPublished() {
        Comic comic = daily(TODAY.minusDays(20));
        comic.setPublicationDays(List.of(DayOfWeek.MONDAY));
        dailySourceHasEverything();

        service.run(null, comic.getId());

        assertThat(storedDates).isNotEmpty().allMatch(date -> date.getDayOfWeek() == DayOfWeek.MONDAY);
    }

    @Test
    void trustsTheDiskOverAnIndexThatLacksADate() {
        daily(TODAY.minusDays(8));
        when(storageFacade.stripExists(any(), any())).thenReturn(true);

        assertThat(service.hasMissingStrips()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"UNAVAILABLE, 3", "ERROR, 3", "RATE_LIMITED, 1", "BLOCKED, 3"})
    void stopsWhenTheSiteIsBroken(FailureKind kind, int expectedRequests) {
        numbered(50);
        when(stripDownloads.downloadStripByNumber(any(), anyInt())).thenReturn(Optional.of(failure(kind)));

        assertThat(service.run(null, null)).isEqualTo(new ArchiveRunResult(expectedRequests, 0));
        assertThat(service.hasMissingStrips()).isTrue();
    }

    @Test
    void keepsAskingThroughAYearWithoutStrips() {
        daily(TODAY.minusDays(40));
        when(stripDownloads.downloadStripForDate(any(), any(), anyBoolean())).thenReturn(Optional.of(failure(FailureKind.UNAVAILABLE)));

        assertThat(service.run(null, null).attempted()).isEqualTo(40 - RECENT_DAYS + 1);
    }

    @Test
    void oneSourceStoppingDoesNotHoldUpAnother() {
        numbered(20);
        daily(TODAY.minusDays(10));
        when(stripDownloads.downloadStripByNumber(any(), anyInt())).thenReturn(Optional.of(failure(FailureKind.RATE_LIMITED)));
        dailySourceHasEverything();

        assertThat(service.run("ALL", null)).isEqualTo(new ArchiveRunResult(5, 4));
        verify(stripDownloads, times(1)).downloadStripByNumber(any(), anyInt());
    }

    @Test
    void honoursTheDailyLimit() {
        maxPerDay = 3;
        startOn(TODAY, 100);
        numbered(50);
        numberedSourceHasAllBut(0);

        assertThat(service.run(null, null).attempted()).isEqualTo(3);
        assertThat(service.run(null, null).attempted()).isZero();
        assertThat(service.hasMissingStrips()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"true, 5, true", "false, 5, false", "true, , false"})
    void waitsWhileTheNumbersAreUnknown(boolean indexReadable, Integer lastStrip, boolean expected) {
        Comic comic = numbered(5);
        comic.setLastStripNumber(lastStrip);
        numbersReadable = indexReadable;

        assertThat(service.hasMissingStrips()).isEqualTo(expected);
        assertThat(state.completedArchive(comic)).isEmpty();
        verifyNoInteractions(stripDownloads);
    }

    @Test
    void waitsWhileTheStartIsUnknown() {
        Comic numbered = numbered(5);
        numbered.setFirstStripNumber(null);
        Comic daily = daily(null);

        assertThat(service.hasMissingStrips()).isFalse();
        assertThat(state.completedArchive(daily)).isEmpty();
    }

    @Test
    void aRunFindsAnUnknownLatestStrip() {
        numbered(3).setLastStripNumber(null);
        when(stripDownloads.downloadLatestStrip(any())).thenReturn(Optional.of(success().toBuilder().stripNumber(3).build()));
        storedNumbers.addAll(List.of(1, 2, 3));

        assertThat(service.run(null, null)).isEqualTo(new ArchiveRunResult(0, 0));
        verify(stripDownloads, never()).downloadStripByNumber(any(), anyInt());
    }

    @Test
    void fetchesNothingWhereArchivesAreCopiedFromDev() {
        when(dev.isConfigured()).thenReturn(true);

        assertThat(service.hasMissingStrips()).isFalse();
        assertThat(service.run(null, null)).isEqualTo(new ArchiveRunResult(0, 0));
        verifyNoInteractions(comicRecords);
    }

    @Test
    void anAdminsChoiceBeatsTheSourcesSetting() {
        comic(1, NUMBERED).setFullArchive(false);

        assertThat(service.hasMissingStrips()).isFalse();
        assertThat(service.run(null, null)).isEqualTo(new ArchiveRunResult(0, 0));
    }

    @Test
    void stopsAtOnceWhenTheArchiveIsSwitchedOff() {
        Comic comic = numbered(20);
        when(stripDownloads.downloadStripByNumber(any(), anyInt())).thenAnswer(invocation -> {
            comic.setFullArchive(false);
            storedNumbers.add(invocation.getArgument(1));
            return Optional.of(success());
        });

        assertThat(service.run(null, null)).isEqualTo(new ArchiveRunResult(1, 1));
    }

    @Test
    void reportsHowFarTheArchiveIsAndTriesGivenUpStripsAgainWhenAsked() {
        Comic comic = numbered(6);
        assertThat(service.progress(comic)).hasValueSatisfying(progress -> {
            assertThat(progress.status()).isEqualTo(ArchiveStatus.IN_PROGRESS);
            assertThat(progress.stripsLeft()).isEqualTo(6);
        });

        numberedSourceHasAllBut(4);
        service.run(null, null);
        service.run(null, null);
        assertThat(service.progress(comic)).hasValueSatisfying(progress -> {
            assertThat(progress.status()).isEqualTo(ArchiveStatus.COMPLETE);
            assertThat(progress.completedAt()).isNotNull();
            assertThat(progress.stripsLeft()).isZero();
            assertThat(progress.stripsGivenUp()).isEqualTo(1);
        });

        numberedSourceHasAllBut(0);
        assertThat(state.retryArchiveGivenUp(comic)).isEqualTo(1);
        assertThat(state.retryArchiveGivenUp(comic)).isZero();
        assertThat(service.run(null, null)).isEqualTo(new ArchiveRunResult(1, 1));
        assertThat(service.progress(comic)).hasValueSatisfying(progress -> {
            assertThat(progress.status()).isEqualTo(ArchiveStatus.COMPLETE);
            assertThat(progress.stripsGivenUp()).isZero();
        });
    }

    @Test
    void reportsAnArchiveThatIsOffWaitingOrNotPossible() {
        Comic comic = daily(null);
        assertThat(service.progress(comic)).contains(new ArchiveProgress(ArchiveStatus.IN_PROGRESS, null, null, 0));

        comic.setFullArchive(false);
        assertThat(service.progress(comic)).contains(new ArchiveProgress(ArchiveStatus.OFF, null, null, 0));

        comic.setSource("gocomics");
        assertThat(service.progress(comic)).isEmpty();
    }

    private void startOn(LocalDate today, int maxPerRun) {
        Clock clock = Clock.fixed(today.atTime(LocalTime.NOON).atZone(ZONE).toInstant(), ZONE);
        BackfillSourceConfig wanted = BackfillSourceConfig.builder().fullArchive(true).recentDays(RECENT_DAYS).maxPerDay(maxPerDay).build();
        BackfillConfigurationService config = BackfillConfigurationService.builder().maxConsecutiveFailures(3).sources(Map.of(NUMBERED, wanted, DAILY, wanted)).build();
        CacheProperties cache = CacheProperties.builder().location(tempDir.toString()).build();
        state = new BackfillStateService(cache, GsonUtils.createGson(), config, clock);
        StoredStripMemory storedStrips = new StoredStripMemory(storageFacade, config, clock);
        MissingDates missingDates = new MissingDates(config, state, downloaderFacade, storedStrips, clock);
        BackfillCandidates candidates = new BackfillCandidates(comicRecords, config, sources, state);
        ArchiveBackfillStrategy strategy = new ArchiveBackfillStrategy(state, dateIndex, downloaderFacade, missingDates,
                new NumberedStrips(stripDownloads, stripNumbers), storedStrips);
        service = new ArchiveBackfillService(strategy, candidates, config, state, dev, stripDownloads, maxPerRun);
    }

    private Comic numbered(int lastStrip) {
        Comic comic = comic(1, NUMBERED);
        comic.setFirstStripNumber(1);
        comic.setLastStripNumber(lastStrip);
        when(downloaderFacade.isIndexedSource(NUMBERED)).thenReturn(true);
        return comic;
    }

    private Comic daily(LocalDate start) {
        Comic comic = comic(2, DAILY);
        comic.setSourceStartDate(start);
        when(downloaderFacade.isIndexedSource(DAILY)).thenReturn(false);
        return comic;
    }

    private Comic comic(int id, String source) {
        Comic comic = new Comic();
        comic.setId(id);
        comic.setName(source);
        comic.setSource(source);
        comic.setActive(true);
        ComicSource archiveSource = mock(ComicSource.class);
        when(archiveSource.archiveAvailable()).thenReturn(true);
        when(sources.find(eq(source))).thenReturn(Optional.of(archiveSource));
        comics.add(comic);
        return comic;
    }

    private void numberedSourceHasAllBut(int missing) {
        when(stripDownloads.downloadStripByNumber(any(), anyInt())).thenAnswer(invocation -> {
            int number = invocation.getArgument(1);
            if (number == missing) {
                return Optional.of(failure(FailureKind.UNAVAILABLE));
            }
            storedNumbers.add(number);
            return Optional.of(success());
        });
    }

    private void dailySourceHasEverything() {
        when(stripDownloads.downloadStripForDate(any(), any(), eq(true))).thenAnswer(invocation -> {
            storedDates.add(invocation.getArgument(1));
            return Optional.of(success());
        });
    }

    private static ComicDownloadResult success() {
        return ComicDownloadResult.success(ComicDownloadRequest.builder().build(), new byte[0]);
    }

    private static ComicDownloadResult failure(FailureKind kind) {
        return ComicDownloadResult.failure(ComicDownloadRequest.builder().build(), "failed", kind);
    }
}
