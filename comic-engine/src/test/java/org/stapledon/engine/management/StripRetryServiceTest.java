package org.stapledon.engine.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskRejectedException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.stream.Stream;

import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.management.StripRetryService.Outcome;

@ExtendWith(MockitoExtension.class)
class StripRetryServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-08T16:00:00Z"), ZoneId.of("America/Toronto"));
    private static final LocalDate DATE = LocalDate.of(2026, 10, 6);
    private static final ComicItem COMIC = ComicItem.builder().id(-7).name("Daily").source("gocomics").build();

    @Mock
    private ComicRecordService comics;
    @Mock
    private StripDownloadService stripDownloads;
    @Mock
    private ComicStorageFacade storageFacade;
    @Mock
    private DownloaderFacade downloaderFacade;

    private final List<Runnable> queued = new ArrayList<>();
    private StripRetryService service;

    @BeforeEach
    void setUp() {
        service = service(queued::add);
    }

    private StripRetryService service(Executor executor) {
        return new StripRetryService(comics, stripDownloads, storageFacade, downloaderFacade, executor, CLOCK);
    }

    @Test
    void refusesAnUnknownComic() {
        assertThat(service.request(42, DATE)).isEqualTo(Outcome.COMIC_NOT_FOUND);
        assertThat(queued).isEmpty();
    }

    @Test
    void refusesAFutureDate() {
        when(comics.getComic(-7)).thenReturn(Optional.of(COMIC));

        assertThat(service.request(-7, LocalDate.of(2026, 10, 9))).isEqualTo(Outcome.FUTURE_DATE);
        assertThat(queued).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void refusesAComicWithoutASource(String source) {
        when(comics.getComic(-7)).thenReturn(Optional.of(COMIC.toBuilder().source(source).build()));

        assertThat(service.request(-7, DATE)).isEqualTo(Outcome.NO_SOURCE);
        assertThat(queued).isEmpty();
    }

    @Test
    void refusesANumberedSource() {
        when(comics.getComic(-7)).thenReturn(Optional.of(COMIC));
        when(downloaderFacade.isIndexedSource("gocomics")).thenReturn(true);

        assertThat(service.request(-7, DATE)).isEqualTo(Outcome.NUMBERED_SOURCE);
        assertThat(queued).isEmpty();
    }

    @Test
    void refusesAStripAlreadyOnDisk() {
        when(comics.getComic(-7)).thenReturn(Optional.of(COMIC));
        when(storageFacade.comicStripExists(ComicIdentifier.from(COMIC), DATE)).thenReturn(true);

        assertThat(service.request(-7, DATE)).isEqualTo(Outcome.ALREADY_ON_DISK);
        assertThat(queued).isEmpty();
    }

    @Test
    void queuesADuplicateRequestOnce() {
        when(comics.getComic(-7)).thenReturn(Optional.of(COMIC));

        assertThat(service.request(-7, DATE)).isEqualTo(Outcome.QUEUED);
        assertThat(service.request(-7, DATE)).isEqualTo(Outcome.QUEUED);

        assertThat(queued).hasSize(1);
        assertThat(service.isPending(-7, DATE)).isTrue();
        assertThat(service.isPending(-7, DATE.minusDays(1))).isFalse();
    }

    static Stream<Optional<ComicDownloadResult>> downloadResults() {
        return Stream.of(Optional.empty(), Optional.of(ComicDownloadResult.success(null, new byte[0])),
                Optional.of(ComicDownloadResult.failure(null, "gone")));
    }

    @ParameterizedTest
    @MethodSource("downloadResults")
    void downloadsFailingFastAndClearsPending(Optional<ComicDownloadResult> result) {
        when(comics.getComic(-7)).thenReturn(Optional.of(COMIC));
        when(stripDownloads.downloadComicForDate(COMIC, DATE, true)).thenReturn(result);
        service.request(-7, DATE);

        queued.getFirst().run();

        verify(stripDownloads).downloadComicForDate(COMIC, DATE, true);
        assertThat(service.isPending(-7, DATE)).isFalse();
    }

    @Test
    void clearsPendingAfterAnException() {
        when(comics.getComic(-7)).thenReturn(Optional.of(COMIC));
        when(stripDownloads.downloadComicForDate(COMIC, DATE, true)).thenThrow(new IllegalStateException("boom"));
        service.request(-7, DATE);

        queued.getFirst().run();

        assertThat(service.isPending(-7, DATE)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"1", "2"})
    void reportsAFullQueueAndLeavesNothingPending(int attempts) {
        when(comics.getComic(-7)).thenReturn(Optional.of(COMIC));
        List<Runnable> rejected = new ArrayList<>();
        StripRetryService full = service(task -> {
            rejected.add(task);
            throw new TaskRejectedException("full");
        });

        for (int i = 0; i < attempts; i++) {
            assertThat(full.request(-7, DATE)).isEqualTo(Outcome.QUEUE_FULL);
        }

        assertThat(rejected).hasSize(attempts);
        assertThat(full.isPending(-7, DATE)).isFalse();
        verify(comics, times(attempts)).getComic(-7);
        verify(stripDownloads, never()).downloadComicForDate(COMIC, DATE, true);
    }
}
