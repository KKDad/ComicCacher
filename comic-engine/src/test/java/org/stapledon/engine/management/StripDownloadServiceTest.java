package org.stapledon.engine.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.stapledon.engine.management.TestComics.NO_CACHE;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.stapledon.common.dto.ComicConfig;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.SaveResult;
import org.stapledon.common.dto.StartSource;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.service.ComicConfigurationService;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.service.RetrievalStatusService;
import org.stapledon.engine.downloader.DownloaderFacade;

@ExtendWith(MockitoExtension.class)
class StripDownloadServiceTest {

    @Mock
    private ComicStorageFacade storageFacade;

    @Mock
    private ComicConfigurationService configFacade;

    @Mock
    private DownloaderFacade downloaderFacade;

    @Mock
    private RetrievalStatusService retrievalStatusService;

    private ComicRecordService comics;
    private StripDownloadService service;
    private ComicItem testComic;
    private final byte[] testImageData = "test image data".getBytes();

    @BeforeEach
    void setUp() {
        testComic = TestComics.comic();
        when(configFacade.loadComicConfig()).thenReturn(TestComics.config(testComic));
        // Report an avatar for the test comic so refreshComicList() doesn't flag avatarAvailable as stale
        when(storageFacade.avatarExists(ComicIdentifier.from(testComic))).thenReturn(true);
        comics = new ComicRecordService(storageFacade, configFacade, NO_CACHE);
        service = service(Clock.systemDefaultZone());
    }

    /** Sources are downloaded inline, not in parallel. */
    private StripDownloadService service(Clock clock) {
        return new StripDownloadService(comics, storageFacade, configFacade, downloaderFacade, retrievalStatusService, Runnable::run, clock);
    }

    @Test
    void shouldDownloadAndSaveEveryComicOfADate() {
        // Arrange
        ComicDownloadRequest request = ComicDownloadRequest.builder().comicId(1).comicName("Test Comic")
                .source("gocomics").sourceIdentifier("testcomic").date(LocalDate.now()).build();

        ComicDownloadResult result = ComicDownloadResult.builder().request(request).successful(true)
                .imageData(testImageData).build();

        // Mock: comic doesn't exist on disk yet
        when(storageFacade.comicStripExists(any(ComicIdentifier.class), any())).thenReturn(false);

        // Mock: download succeeds
        when(downloaderFacade.downloadComic(any())).thenReturn(result);

        // Mock: save succeeds
        when(storageFacade.saveComicStripWithResult(any(ComicIdentifier.class), any(), any(ComicSaveData.class)))
                .thenReturn(SaveResult.saved());

        // Act
        List<ComicDownloadResult> results = service.updateComicsForDate(LocalDate.now(), null);

        // Assert
        assertThat(results).containsExactly(result);
        verify(storageFacade).comicStripExists(any(ComicIdentifier.class), any());
        verify(downloaderFacade).downloadComic(any());
        verify(storageFacade).saveComicStripWithResult(any(ComicIdentifier.class), any(),
                argThat((ComicSaveData data) -> data.imageData() == testImageData));
        verify(configFacade).saveComicConfig(any());
    }

    // 2026-10-08 is a Thursday
    static Stream<Arguments> comicsForThursday() {
        return Stream.of(
                Arguments.of("active, published every day", true, null, true),
                Arguments.of("active, no publication days listed", true, List.of(), true),
                Arguments.of("active, published on Thursdays", true, List.of(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), true),
                Arguments.of("active, not published on Thursdays", true, List.of(DayOfWeek.SUNDAY), false),
                Arguments.of("inactive", false, null, false),
                Arguments.of("inactive, published on Thursdays", false, List.of(DayOfWeek.THURSDAY), false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("comicsForThursday")
    void updateComicsForDateSkipsInactiveComicsAndNonPublicationDays(String name, boolean active, List<DayOfWeek> publicationDays, boolean downloaded) {
        LocalDate thursday = LocalDate.of(2026, 10, 8);
        comics.updateComic(1, current -> current.toBuilder().active(active).publicationDays(publicationDays).build());
        if (downloaded) {
            when(downloaderFacade.downloadComic(any())).thenAnswer(invocation -> ComicDownloadResult.failure(invocation.getArgument(0), "HTTP 503"));
        }

        List<ComicDownloadResult> results = service.updateComicsForDate(thursday, null);

        assertThat(results).hasSize(downloaded ? 1 : 0);
        verify(downloaderFacade, times(downloaded ? 1 : 0)).downloadComic(any());
    }

    @ParameterizedTest(name = "held back {0} days, {1} days old: asked for = {2}")
    @CsvSource({"0, 0, true", "190, 0, false", "190, 189, false", "190, 190, true"})
    void updateComicsForDateSkipsDatesTheSourceStillHoldsBack(int releaseDelay, int age, boolean downloaded) {
        LocalDate date = LocalDate.now().minusDays(age);
        when(downloaderFacade.releaseDelayDays(any())).thenReturn(releaseDelay);
        if (downloaded) {
            when(downloaderFacade.downloadComic(any())).thenAnswer(invocation -> ComicDownloadResult.failure(invocation.getArgument(0), "HTTP 503"));
        }

        service.updateComicsForDate(date, null);

        verify(downloaderFacade, times(downloaded ? 1 : 0)).downloadComic(any());
    }

    @Test
    void updateComicsForDateStopsASourceAfterThreeBlockedInARow() {
        LocalDate date = LocalDate.of(2026, 10, 8);
        ComicConfig comicConfig = new ComicConfig();
        Map<Integer, ComicItem> items = new ConcurrentHashMap<>();
        for (int id = 1; id <= 5; id++) {
            items.put(id, testComic.toBuilder().id(id).name("Comic " + id).sourceIdentifier("comic" + id).build());
        }
        comicConfig.setItems(items);
        when(configFacade.loadComicConfig()).thenReturn(comicConfig);
        when(downloaderFacade.downloadComic(any())).thenAnswer(invocation -> ComicDownloadResult.failure(invocation.getArgument(0),
                "Blocked (HTTP 403)", ComicDownloadResult.FailureKind.BLOCKED, 403));

        List<ComicDownloadResult> results = service.updateComicsForDate(date, null);

        assertThat(results).hasSize(3).allMatch(ComicDownloadResult::isBlocked);
        verify(downloaderFacade, times(3)).downloadComic(any());
    }

    @Test
    void updateComicsForDateRethrowsSoTheBatchStepFails() {
        when(configFacade.loadComicConfig()).thenThrow(new IllegalStateException("config unreadable"));

        // It used to log and return an empty list, so ComicDownloadJob finished COMPLETED having downloaded nothing
        assertThatThrownBy(() -> service.updateComicsForDate(LocalDate.of(2026, 9, 24), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2026-09-24")
                .hasRootCauseMessage("config unreadable");
    }

    @Test
    void downloadComicForDateSavesNothingWhenTheDownloadFails() {
        ComicDownloadResult failed = ComicDownloadResult.failure(ComicDownloadRequest.builder().build(), "HTTP 503");
        when(downloaderFacade.downloadComic(any())).thenReturn(failed);

        assertThat(service.downloadComicForDate(testComic, LocalDate.now(), false)).contains(failed);
        verify(storageFacade, never()).saveComicStripWithResult(any(ComicIdentifier.class), any(), any(ComicSaveData.class));
    }

    @Test
    void shouldRecordStorageErrorWhenSaveFails() {
        // Arrange
        ComicDownloadResult result = ComicDownloadResult.builder().request(ComicDownloadRequest.builder().build())
                .successful(true).imageData(testImageData).build();

        when(downloaderFacade.downloadComic(any())).thenReturn(result);
        when(storageFacade.saveComicStripWithResult(any(ComicIdentifier.class), any(), any(ComicSaveData.class)))
                .thenReturn(SaveResult.ioError("disk full"));

        // Act
        service.downloadComicForDate(testComic, LocalDate.now(), false);

        // Assert - the downloader's SUCCESS record is replaced with STORAGE_ERROR, and newest is not advanced
        ArgumentCaptor<ComicRetrievalRecord> record = ArgumentCaptor.forClass(ComicRetrievalRecord.class);
        verify(retrievalStatusService).recordRetrievalResult(record.capture());
        assertThat(record.getValue().getComicName()).isEqualTo("Test Comic");
        assertThat(record.getValue().getStatus()).isEqualTo(ComicRetrievalStatus.STORAGE_ERROR);
        assertThat(record.getValue().getErrorMessage()).contains("disk full");
        verify(configFacade, never()).saveComicConfig(any());
    }

    private void givenDownloadedStrip(ComicItem comic, LocalDate date, Integer stripNumber) {
        when(downloaderFacade.downloadComic(any(ComicDownloadRequest.class))).thenAnswer(i -> ComicDownloadResult.successWithMetadata(
                i.getArgument(0), testImageData, null, stripNumber, StripText.NONE));
        when(storageFacade.saveComicStripWithResult(eq(ComicIdentifier.from(comic)), eq(date), any(ComicSaveData.class)))
                .thenReturn(SaveResult.saved());
    }

    void downloadComicForDateOnlyWidensTheStoredRange(LocalDate date, LocalDate oldest, LocalDate newest) {
        ComicItem comic = testComic.toBuilder().oldest(LocalDate.of(2024, 3, 1)).newest(LocalDate.of(2024, 3, 10)).build();
        comics.updateComic(1, _ -> comic);
        givenDownloadedStrip(comic, date, null);

        service.downloadComicForDate(comic, date, true);

        ComicItem saved = comics.getComic(1).orElseThrow();
        assertThat(saved.getOldest()).isEqualTo(oldest);
        assertThat(saved.getNewest()).isEqualTo(newest);
    }

    @Test
    void downloadComicForDateWithAStaleArgumentKeepsNewerStoredValues() {
        ComicItem stale = testComic.toBuilder().oldest(LocalDate.of(2024, 3, 1)).newest(LocalDate.of(2024, 3, 10)).lastStripNumber(5).build();
        ComicItem stored = stale.toBuilder().oldest(LocalDate.of(2024, 1, 1)).newest(LocalDate.of(2024, 6, 1)).lastStripNumber(50).build();
        comics.updateComic(1, _ -> stored);
        LocalDate date = LocalDate.of(2024, 2, 1);
        givenDownloadedStrip(stale, date, 10);

        service.downloadComicForDate(stale, date, true);

        assertThat(comics.getComic(1).orElseThrow()).isEqualTo(stored);
    }

    @Test
    void downloadComicForDateWritesAnIndexedResultOnce() {
        ComicItem comic = testComic.toBuilder().oldest(LocalDate.of(2024, 3, 1)).newest(LocalDate.of(2024, 3, 10)).lastStripNumber(5).build();
        comics.updateComic(1, _ -> comic);
        Mockito.clearInvocations(configFacade);
        LocalDate date = LocalDate.of(2024, 3, 11);
        givenDownloadedStrip(comic, date, 6);

        service.downloadComicForDate(comic, date, true);

        verify(configFacade).saveComicConfig(any());
        ComicItem saved = comics.getComic(1).orElseThrow();
        assertThat(saved.getNewest()).isEqualTo(date);
        assertThat(saved.getLastStripNumber()).isEqualTo(6);
    }

    @Test
    void downloadComicForDateWritesNothingWhenNothingChanged() {
        ComicItem comic = testComic.toBuilder().oldest(LocalDate.of(2024, 3, 1)).newest(LocalDate.of(2024, 3, 10)).build();
        comics.updateComic(1, _ -> comic);
        Mockito.clearInvocations(configFacade);
        LocalDate date = LocalDate.of(2024, 3, 5);
        givenDownloadedStrip(comic, date, null);

        service.downloadComicForDate(comic, date, true);

        verify(configFacade, never()).saveComicConfig(any());
    }

    @ParameterizedTest
    @CsvSource({"3, 3, DETECTED", "12, 10, ", ", 10, "})
    void aLowerStoredStripNumberCorrectsTheFirstStrip(Integer stripNumber, int firstStripNumber, StartSource startSource) {
        LocalDate date = LocalDate.of(2024, 3, 5);
        comics.updateComic(1, current -> current.toBuilder().firstStripNumber(10).build());
        givenDownloadedStrip(testComic, date, stripNumber);

        service.downloadComicForDate(testComic, date, true);

        ComicItem saved = comics.getComic(1).orElseThrow();
        assertThat(saved.getFirstStripNumber()).isEqualTo(firstStripNumber);
        assertThat(saved.getStartSource()).isEqualTo(startSource);
    }

    /** The download paths, each given a snapshot of the comic taken before the download. */
    enum DownloadPath {
        DAILY_RUN,
        INDEXED_DAILY_RUN,
        LATEST_INDEXED,
        INDEXED_STRIP,
        ONE_DATE
    }

    /** Runs a download of a strip dated {@code date}, doing {@code meanwhile} while the source is answering. */
    private void download(DownloadPath path, LocalDate date, SaveResult saveResult, Runnable meanwhile) {
        service = service(Clock.fixed(date.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC));
        ComicItem snapshot = comics.getComic(1).orElseThrow();
        boolean indexed = path == DownloadPath.INDEXED_DAILY_RUN || path == DownloadPath.LATEST_INDEXED || path == DownloadPath.INDEXED_STRIP;
        Answer<ComicDownloadResult> answer = _ -> {
            meanwhile.run();
            return ComicDownloadResult.builder().request(ComicDownloadRequest.builder().build()).successful(true).imageData(testImageData)
                    .actualDate(date).stripNumber(indexed ? 7 : null).build();
        };
        when(storageFacade.saveComicStripWithResult(any(ComicIdentifier.class), eq(date), any(ComicSaveData.class))).thenReturn(saveResult);
        switch (path) {
            case DAILY_RUN -> {
                when(downloaderFacade.downloadComic(any())).thenAnswer(answer);
                service.updateComicsForDate(date, null);
            }
            case INDEXED_DAILY_RUN -> {
                when(downloaderFacade.isIndexedSource("gocomics")).thenReturn(true);
                when(downloaderFacade.downloadLatestStrip(any())).thenAnswer(answer);
                service.updateComicsForDate(date, null);
            }
            case LATEST_INDEXED -> {
                when(downloaderFacade.downloadLatestStrip(any())).thenAnswer(answer);
                service.downloadLatestIndexedComic(snapshot);
            }
            case INDEXED_STRIP -> {
                when(downloaderFacade.downloadStrip(any(), eq(7))).thenAnswer(answer);
                service.downloadComicByStripNumber(snapshot, 7);
            }
            // ONE_DATE
            default -> {
                when(downloaderFacade.downloadComic(any())).thenAnswer(answer);
                service.downloadComicForDate(snapshot, date, true);
            }
        }
    }

    @ParameterizedTest
    @EnumSource
    void anEditMadeDuringADownloadIsKept(DownloadPath path) {
        LocalDate date = LocalDate.now().plusDays(1);

        download(path, date, SaveResult.saved(), () -> comics.updateComic(1, current -> current.toBuilder()
                .active(false).author("Edited").sourceStartDate(LocalDate.of(1990, 1, 1)).startSource(StartSource.MANUAL).build()));

        ComicItem saved = comics.getComic(1).orElseThrow();
        assertThat(saved.isActive()).isFalse();
        assertThat(saved.getAuthor()).isEqualTo("Edited");
        assertThat(saved.getSourceStartDate()).isEqualTo(LocalDate.of(1990, 1, 1));
        assertThat(saved.getStartSource()).isEqualTo(StartSource.MANUAL);
        assertThat(saved.getNewest()).isEqualTo(date);
    }

    @ParameterizedTest
    @EnumSource
    void anOlderStripKeepsNewestAndEdits(DownloadPath path) {
        LocalDate date = testComic.getOldest().minusDays(5);

        download(path, date, SaveResult.saved(), () -> comics.updateComic(1, current -> current.toBuilder().author("Edited").build()));

        ComicItem saved = comics.getComic(1).orElseThrow();
        assertThat(saved.getNewest()).isEqualTo(testComic.getNewest());
        assertThat(saved.getOldest()).isEqualTo(date);
        assertThat(saved.getAuthor()).isEqualTo("Edited");
    }

    @ParameterizedTest
    @EnumSource
    void aSkippedDuplicateIsNotRecordedAsAStrip(DownloadPath path) {
        download(path, LocalDate.now().plusDays(1), SaveResult.duplicateSkipped(testComic.getNewest()), () -> { });

        assertThat(comics.getComic(1).orElseThrow().getNewest()).isEqualTo(testComic.getNewest());
        verify(configFacade, never()).saveComicConfig(any());
    }

    @ParameterizedTest(name = "date already stored: {0}")
    @ValueSource(booleans = {true, false})
    void aNumberedStripThatCannotBeKeptIsReportedAsADuplicate(boolean dateStored) {
        LocalDate date = LocalDate.of(2024, 5, 1);
        when(downloaderFacade.downloadStrip(any(), eq(7))).thenReturn(ComicDownloadResult.builder().request(ComicDownloadRequest.builder().build())
                .successful(true).imageData(testImageData).actualDate(date).stripNumber(7).build());
        when(storageFacade.comicStripExists(ComicIdentifier.from(testComic), date)).thenReturn(dateStored);
        if (!dateStored) {
            when(storageFacade.saveComicStripWithResult(any(ComicIdentifier.class), eq(date), any(ComicSaveData.class)))
                    .thenReturn(SaveResult.duplicateSkipped(testComic.getNewest()));
        }

        Optional<ComicDownloadResult> result = service.downloadComicByStripNumber(comics.getComic(1).orElseThrow(), 7);

        assertThat(result).map(ComicDownloadResult::getSaveOutcome).contains(SaveResult.Outcome.DUPLICATE_SKIPPED);
    }

    @Test
    void aComicDeletedDuringItsDownloadStaysDeleted() {
        ComicItem snapshot = testComic;
        LocalDate date = LocalDate.now();
        when(storageFacade.deleteComic(any(ComicIdentifier.class))).thenReturn(true);
        when(configFacade.saveComicConfig(any())).thenReturn(true);
        when(downloaderFacade.downloadComic(any())).thenAnswer(_ -> {
            comics.deleteComic(1);
            return ComicDownloadResult.success(ComicDownloadRequest.builder().build(), testImageData);
        });

        assertThat(service.downloadComicForDate(snapshot, date, true)).isEmpty();

        assertThat(comics.getComic(1)).isEmpty();
        verify(storageFacade, never()).saveComicStripWithResult(any(ComicIdentifier.class), any(), any(ComicSaveData.class));
    }
}
