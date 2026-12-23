package org.stapledon.engine.downloader;

import static org.mockito.Mockito.withSettings;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.stream.Stream;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.service.RetrievalStatusService;

@ExtendWith(MockitoExtension.class)
class ComicDownloaderFacadeTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-08T12:00:00Z"), ZoneOffset.UTC);

    private final LocalDate testDate = LocalDate.of(2023, 1, 1);
    private final byte[] testImageData = "test-image-data".getBytes();
    private DownloaderFacade facade;
    @Mock
    private DailyComicDownloaderStrategy goComicsStrategy;
    @Mock
    private DailyComicDownloaderStrategy comicsKingdomStrategy;

    @BeforeEach
    void setUp() {
        facade = new ComicDownloaderFacade(
                Mockito.mock(org.stapledon.common.service.RetrievalStatusService.class), Clock.systemDefaultZone());
        facade.registerDownloaderStrategy("gocomics", goComicsStrategy);
        facade.registerDownloaderStrategy("comicskingdom", comicsKingdomStrategy);
    }

    @Test
    void shouldDownloadComicSuccessfully() {
        // Arrange
        ComicDownloadRequest request = ComicDownloadRequest.builder()
                .comicId(1)
                .comicName("calvin")
                .source("gocomics")
                .sourceIdentifier("calvinandhobbes")
                .date(testDate)
                .build();

        ComicDownloadResult expectedResult = ComicDownloadResult.success(request, testImageData);
        when(goComicsStrategy.downloadStrip(request)).thenReturn(expectedResult);

        // Act
        ComicDownloadResult result = facade.downloadStrip(request);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.isSuccessful()).isTrue();
        assertThat(result.getImageData()).isEqualTo(testImageData);
        assertThat(result.getRequest()).isEqualTo(request);
        verify(goComicsStrategy).downloadStrip(request);
        verify(comicsKingdomStrategy, never()).downloadStrip(any());
    }

    @ParameterizedTest
    @CsvSource({"ended, true", "running, false", "gocomics, false", "unknown, false"})
    void onlyAnIndexedStrategySaysItsRunHasEnded(String source, boolean ended) {
        IndexedComicDownloaderStrategy finished = Mockito.mock(IndexedComicDownloaderStrategy.class, withSettings().defaultAnswer(_ -> true));
        IndexedComicDownloaderStrategy running = Mockito.mock(IndexedComicDownloaderStrategy.class);
        facade.registerDownloaderStrategy("ended", finished);
        facade.registerDownloaderStrategy("running", running);

        assertThat(facade.hasRunEnded(source)).isEqualTo(ended);
        assertThat(facade.publishesIrregularly(source)).isEqualTo(ended);
    }

    @ParameterizedTest
    @CsvSource({"early, true", "gocomics, false", "unknown, false"})
    void onlyADailyStrategyHoldsStripsBack(String source, boolean heldBack) throws IOException {
        DailyComicDownloaderStrategy early = Mockito.mock(DailyComicDownloaderStrategy.class, withSettings().defaultAnswer(_ -> true));
        facade.registerDownloaderStrategy("early", early);

        assertThat(facade.isHeldBack(source, testDate)).isEqualTo(heldBack);
    }

    @Test
    void shouldReturnFailureWhenStrategyNotFound() {
        // Arrange
        ComicDownloadRequest request = ComicDownloadRequest.builder()
                .comicId(1)
                .comicName("calvin")
                .source("unknown")
                .sourceIdentifier("calvinandhobbes")
                .date(testDate)
                .build();

        // Act
        ComicDownloadResult result = facade.downloadStrip(request);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.isSuccessful()).isFalse();
        assertThat(result.getErrorMessage().contains("No downloader strategy registered")).isTrue();
        verify(goComicsStrategy, never()).downloadStrip(any());
        verify(comicsKingdomStrategy, never()).downloadStrip(any());
    }

    @Test
    void shouldReturnFailureWhenStrategyThrowsException() {
        // Arrange
        ComicDownloadRequest request = ComicDownloadRequest.builder()
                .comicId(1)
                .comicName("calvin")
                .source("gocomics")
                .sourceIdentifier("calvinandhobbes")
                .date(testDate)
                .build();

        when(goComicsStrategy.downloadStrip(request)).thenThrow(new RuntimeException("Test exception"));

        // Act
        ComicDownloadResult result = facade.downloadStrip(request);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.isSuccessful()).isFalse();
        assertThat(result.getErrorMessage().contains("Error downloading comic")).isTrue();
        verify(goComicsStrategy).downloadStrip(request);
    }

    static Stream<Arguments> failureRecording() {
        return Stream.of(
                arguments(ComicDownloadResult.FailureKind.RATE_LIMITED, 429, ComicRetrievalStatus.RATE_LIMITED),
                arguments(ComicDownloadResult.FailureKind.UNAVAILABLE, 404, ComicRetrievalStatus.COMIC_UNAVAILABLE),
                arguments(ComicDownloadResult.FailureKind.ERROR, 503, ComicRetrievalStatus.NETWORK_ERROR),
                arguments(ComicDownloadResult.FailureKind.ERROR, null, ComicRetrievalStatus.UNKNOWN_ERROR));
    }

    @ParameterizedTest
    @MethodSource("failureRecording")
    void recordsFailureKindAndHttpStatusInRetrievalRecord(ComicDownloadResult.FailureKind kind, Integer httpStatus, ComicRetrievalStatus expected) {
        RetrievalStatusService retrievalStatusService = Mockito.mock(RetrievalStatusService.class);
        ComicDownloaderFacade recordingFacade = new ComicDownloaderFacade(retrievalStatusService, Clock.systemDefaultZone());
        recordingFacade.registerDownloaderStrategy("gocomics", goComicsStrategy);
        ComicDownloadRequest request = ComicDownloadRequest.builder().comicId(1).comicName("calvin").source("gocomics").date(testDate).build();
        when(goComicsStrategy.downloadStrip(request)).thenReturn(ComicDownloadResult.failure(request, "failed", kind, httpStatus));

        recordingFacade.downloadStrip(request);

        ArgumentCaptor<ComicRetrievalRecord> captor = ArgumentCaptor.forClass(ComicRetrievalRecord.class);
        verify(retrievalStatusService).recordRetrievalResult(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(expected);
        assertThat(captor.getValue().getHttpStatusCode()).isEqualTo(httpStatus);
    }

    @Test
    void recordsAccessDeniedAsStorageError() {
        RetrievalStatusService retrievalStatusService = Mockito.mock(RetrievalStatusService.class);
        ComicDownloaderFacade recordingFacade = new ComicDownloaderFacade(retrievalStatusService, Clock.systemDefaultZone());
        recordingFacade.registerDownloaderStrategy("gocomics", goComicsStrategy);
        ComicDownloadRequest request = ComicDownloadRequest.builder().comicId(1).comicName("calvin").source("gocomics").date(testDate).build();
        when(goComicsStrategy.downloadStrip(request)).thenAnswer(_ -> {
            throw new java.nio.file.AccessDeniedException("/comics/calvin");
        });

        recordingFacade.downloadStrip(request);

        ArgumentCaptor<ComicRetrievalRecord> captor = ArgumentCaptor.forClass(ComicRetrievalRecord.class);
        verify(retrievalStatusService).recordRetrievalResult(captor.capture());
        // AccessDeniedException is an IOException; it used to be filed as NETWORK_ERROR
        assertThat(captor.getValue().getStatus()).isEqualTo(ComicRetrievalStatus.STORAGE_ERROR);
    }

    @Test
    void shouldDownloadAvatarSuccessfully() {
        // Arrange
        int comicId = 1;
        String comicName = "calvin";
        String source = "gocomics";
        String sourceIdentifier = "calvinandhobbes";

        when(goComicsStrategy.downloadAvatar(comicId, comicName, sourceIdentifier))
                .thenReturn(Optional.of(testImageData));

        // Act
        Optional<byte[]> result = facade.downloadAvatar(comicId, comicName, source, sourceIdentifier);

        // Assert
        assertThat(result.isPresent()).isTrue();
        assertThat(result.get()).isEqualTo(testImageData);
        verify(goComicsStrategy).downloadAvatar(comicId, comicName, sourceIdentifier);
        verify(comicsKingdomStrategy, never()).downloadAvatar(anyInt(), anyString(), anyString());
    }

    @Test
    void shouldReturnEmptyWhenAvatarStrategyNotFound() {
        // Arrange
        int comicId = 1;
        String comicName = "calvin";
        String source = "unknown";
        String sourceIdentifier = "calvinandhobbes";

        // Act
        Optional<byte[]> result = facade.downloadAvatar(comicId, comicName, source, sourceIdentifier);

        // Assert
        assertThat(result.isPresent()).isFalse();
        verify(goComicsStrategy, never()).downloadAvatar(anyInt(), anyString(), anyString());
        verify(comicsKingdomStrategy, never()).downloadAvatar(anyInt(), anyString(), anyString());
    }

    /**
     * The three ways a strip is downloaded, all recorded the same way.
     */
    enum Download {
        DAILY("gocomics", DailyComicDownloaderStrategy.class, "comic calvin for date 2023-01-01") {
            @Override
            ComicDownloadResult run(DownloaderFacade facade) {
                return facade.downloadStrip(REQUEST);
            }
        },
        LATEST("freefall", IndexedComicDownloaderStrategy.class, "latest strip for Freefall") {
            @Override
            ComicDownloadResult run(DownloaderFacade facade) {
                return facade.downloadLatestStrip(NUMBERED);
            }
        },
        BY_NUMBER("freefall", IndexedComicDownloaderStrategy.class, "strip #42 for Freefall") {
            @Override
            ComicDownloadResult run(DownloaderFacade facade) {
                return facade.downloadStrip(NUMBERED, 42);
            }
        };

        private static final ComicDownloadRequest REQUEST = ComicDownloadRequest.builder().comicId(1).comicName("calvin").source("gocomics")
                .date(LocalDate.of(2023, 1, 1)).build();
        private static final Comic NUMBERED = Comic.builder().id(2).name("Freefall").source("freefall").build();

        private final String source;
        private final Class<? extends ComicDownloaderStrategy> strategy;
        private final String what;

        Download(String source, Class<? extends ComicDownloaderStrategy> strategy, String what) {
            this.source = source;
            this.strategy = strategy;
            this.what = what;
        }

        abstract ComicDownloadResult run(DownloaderFacade facade);
    }

    @ParameterizedTest
    @EnumSource
    void recordsAStrategyThatThrows(Download download) {
        RetrievalStatusService recorder = Mockito.mock(RetrievalStatusService.class);
        ComicDownloaderFacade recordingFacade = new ComicDownloaderFacade(recorder, CLOCK);
        recordingFacade.registerDownloaderStrategy(download.source, Mockito.mock(download.strategy, _ -> {
            throw new IllegalStateException("boom");
        }));

        ComicDownloadResult result = download.run(recordingFacade);

        assertThat(result.isSuccessful()).isFalse();
        assertThat(result.getFailureKind()).isEqualTo(ComicDownloadResult.FailureKind.ERROR);
        ComicRetrievalRecord recorded = recorded(recorder);
        assertThat(recorded.getStatus()).isEqualTo(ComicRetrievalStatus.UNKNOWN_ERROR);
        assertThat(recorded.getErrorMessage()).isEqualTo("Error downloading " + download.what + ": boom").isEqualTo(result.getErrorMessage());
        assertThat(recorded.getComicDate()).isEqualTo(switch (download) {
            case DAILY -> testDate;
            case LATEST -> LocalDate.now(CLOCK);
            case BY_NUMBER -> null;
        });
    }

    @ParameterizedTest
    @EnumSource
    void recordsASourceWithoutAStrategy(Download download) {
        RetrievalStatusService recorder = Mockito.mock(RetrievalStatusService.class);

        ComicDownloadResult result = download.run(new ComicDownloaderFacade(recorder, CLOCK));

        assertThat(result.getFailureKind()).isEqualTo(ComicDownloadResult.FailureKind.ERROR);
        assertThat(result.getErrorMessage()).contains("downloader strategy", download.source);
        assertThat(recorded(recorder).getStatus()).isEqualTo(ComicRetrievalStatus.UNKNOWN_ERROR);
    }

    @Test
    void recordsAFailedNumberedStripUnderItsNumberNeverADate() {
        RetrievalStatusService recorder = Mockito.mock(RetrievalStatusService.class);
        ComicDownloaderFacade recordingFacade = new ComicDownloaderFacade(recorder, CLOCK);
        // Whatever date the strategy put in its failed result
        ComicDownloadRequest today = ComicDownloadRequest.builder().comicId(2).comicName("Freefall").source("freefall").date(LocalDate.now(CLOCK)).build();
        recordingFacade.registerDownloaderStrategy("freefall",
                Mockito.mock(IndexedComicDownloaderStrategy.class, _ -> ComicDownloadResult.failure(today, "no image")));

        Download.BY_NUMBER.run(recordingFacade);

        ComicRetrievalRecord recorded = recorded(recorder);
        assertThat(recorded.getComicDate()).isNull();
        assertThat(recorded.getStripNumber()).isEqualTo(42);
        assertThat(recorded.getId()).isEqualTo("2_strip-42");
    }

    @ParameterizedTest
    @EnumSource(names = {"LATEST", "BY_NUMBER"})
    void recordsANumberedStripUnderItsOwnDate(Download download) {
        LocalDate stripDate = LocalDate.of(1998, 4, 1);
        RetrievalStatusService recorder = Mockito.mock(RetrievalStatusService.class);
        ComicDownloaderFacade recordingFacade = new ComicDownloaderFacade(recorder, CLOCK);
        recordingFacade.registerDownloaderStrategy("freefall", Mockito.mock(IndexedComicDownloaderStrategy.class, _ -> numberedResult(stripDate)));

        download.run(recordingFacade);

        assertThat(recorded(recorder).getStatus()).isEqualTo(ComicRetrievalStatus.SUCCESS);
        assertThat(recorded(recorder).getComicDate()).isEqualTo(stripDate);
        assertThat(recorded(recorder).getStripNumber()).isEqualTo(42);
    }

    @Test
    void recordsANumberedComicAskedForByDateUnderTheRequestedDate() {
        RetrievalStatusService recorder = Mockito.mock(RetrievalStatusService.class);
        ComicDownloaderFacade recordingFacade = new ComicDownloaderFacade(recorder, CLOCK);
        recordingFacade.registerDownloaderStrategy("freefall", Mockito.mock(IndexedComicDownloaderStrategy.class, _ -> numberedResult(LocalDate.of(1998, 4, 1))));

        recordingFacade.downloadStrip(ComicDownloadRequest.builder().comicId(2).comicName("Freefall").source("freefall").date(testDate).build());

        assertThat(recorded(recorder).getComicDate()).isEqualTo(testDate);
    }

    @Test
    void recordsAnUnclassifiedFailureAsUnknown() {
        RetrievalStatusService recorder = Mockito.mock(RetrievalStatusService.class);
        ComicDownloaderFacade recordingFacade = new ComicDownloaderFacade(recorder, CLOCK);
        recordingFacade.registerDownloaderStrategy("gocomics", goComicsStrategy);
        when(goComicsStrategy.downloadStrip(Download.REQUEST)).thenReturn(ComicDownloadResult.failure(Download.REQUEST, "failed"));

        recordingFacade.downloadStrip(Download.REQUEST);

        assertThat(recorded(recorder).getStatus()).isEqualTo(ComicRetrievalStatus.UNKNOWN_ERROR);
    }

    private ComicDownloadResult numberedResult(LocalDate stripDate) {
        ComicDownloadRequest request = ComicDownloadRequest.builder().comicId(2).comicName("Freefall").source("freefall").date(stripDate).build();
        return ComicDownloadResult.successWithMetadata(request, testImageData, stripDate, 42, StripText.NONE);
    }

    private static ComicRetrievalRecord recorded(RetrievalStatusService recorder) {
        ArgumentCaptor<ComicRetrievalRecord> captor = ArgumentCaptor.forClass(ComicRetrievalRecord.class);
        verify(recorder).recordRetrievalResult(captor.capture());
        return captor.getValue();
    }
}
