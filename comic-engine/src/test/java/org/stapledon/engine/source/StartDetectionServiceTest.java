package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.jsoup.HttpStatusException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.StartSource;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.downloader.RateLimitedException;
import org.stapledon.engine.source.StartDetectionService.DetectionOutcome;

class StartDetectionServiceTest extends SourceServiceTestBase {

    /** The service for a source that asks {@code detector} where comics start. */
    private StartDetectionService servedBy(StartDetector detector) {
        StubSource source = new StubSource("daily") {
            @Override
            public Optional<StartDetector> startDetector() {
                return Optional.of(detector);
            }
        };
        return new StartDetectionService(new SourceRegistry(List.of(source), mock(DownloaderFacade.class)), repository, comics, Runnable::run);
    }

    @Test
    void detectionNeverOverwritesAnAdminsStart() {
        stored.put(1, ComicItem.builder().id(1).name("One").source("daily").sourceIdentifier("one")
                .sourceStartDate(LocalDate.of(2010, 1, 1)).startSource(StartSource.MANUAL).build());
        listInCatalog("one", "One", null);
        refreshes.refresh("daily");
        daily.starts.put("one", StartInfo.ofDate(LocalDate.of(2005, 5, 5)));

        DetectionOutcome outcome = starts.detectStart(stored.get(1));

        assertThat(outcome).isEqualTo(DetectionOutcome.RECORDED);
        assertThat(stored.get(1).getSourceStartDate()).isEqualTo(LocalDate.of(2010, 1, 1));
        assertThat(starts.reportedStart(stored.get(1))).contains(StartInfo.ofDate(LocalDate.of(2005, 5, 5)));
    }

    @Test
    void anAdminsStartSetDuringDetectionWins() {
        stored.put(1, ComicItem.builder().id(1).name("One").source("daily").sourceIdentifier("one").build());
        daily.starts.put("one", StartInfo.ofDate(LocalDate.of(2005, 5, 5)));
        duringTheNextUpdate = () -> stored.computeIfPresent(1, (_, current) -> current.toBuilder()
                .sourceStartDate(LocalDate.of(2010, 1, 1)).startSource(StartSource.MANUAL).build());

        assertThat(starts.detectStart(stored.get(1))).isEqualTo(DetectionOutcome.RECORDED);

        assertThat(stored.get(1).getSourceStartDate()).isEqualTo(LocalDate.of(2010, 1, 1));
        assertThat(stored.get(1).getStartSource()).isEqualTo(StartSource.MANUAL);
    }

    @Test
    void detectionDoesNotBringBackADeletedComic() {
        ComicItem comic = ComicItem.builder().id(1).name("One").source("daily").sourceIdentifier("one").build();
        daily.starts.put("one", StartInfo.ofDate(LocalDate.of(2005, 5, 5)));

        assertThat(starts.detectStart(comic)).isEqualTo(DetectionOutcome.RECORDED);

        assertThat(stored).isEmpty();
    }

    static Stream<Arguments> failedDetections() {
        String url = "https://daily.example/one";
        return Stream.of(
                arguments(new RateLimitedException(url, Optional.empty()), DetectionOutcome.RATE_LIMITED),
                arguments(new HttpStatusException("HTTP error fetching URL", 403, url), DetectionOutcome.BLOCKED),
                arguments(new HttpStatusException("HTTP error fetching URL", 404, url), DetectionOutcome.FAILED),
                arguments(new HttpStatusException("HTTP error fetching URL", 503, url), DetectionOutcome.FAILED),
                arguments(new IOException("connection reset"), DetectionOutcome.FAILED),
                arguments(new IllegalStateException("layout changed"), DetectionOutcome.FAILED));
    }

    @ParameterizedTest
    @MethodSource("failedDetections")
    void detectStartSaysHowTheRequestFailed(Exception failure, DetectionOutcome expected) throws IOException {
        StartDetector failing = mock(StartDetector.class);
        when(failing.detect(any())).thenThrow(failure);
        StartDetectionService failingService = servedBy(failing);

        assertThat(failingService.detectStart(ComicItem.builder().id(1).name("One").source("daily").sourceIdentifier("one").build())).isEqualTo(expected);
    }

    @Test
    void detectMissingStartsIsLimitedPerSource() {
        for (int i = 1; i <= 3; i++) {
            stored.put(i, ComicItem.builder().id(i).name("C" + i).source("daily").sourceIdentifier("c" + i).build());
            daily.starts.put("c" + i, StartInfo.ofDate(LocalDate.of(2000, 1, i)));
        }

        assertThat(starts.detectMissingStarts(2)).isEqualTo(2);
        assertThat(stored.values().stream().filter(c -> c.getSourceStartDate() != null)).hasSize(2);
    }

    @Test
    void detectMissingStartsStopsTheSourceAtARateLimit() throws IOException {
        StartDetector limited = mock(StartDetector.class);
        when(limited.detect(any())).thenThrow(new RateLimitedException("https://daily.example/one", Optional.empty()));
        StartDetectionService limitedService = servedBy(limited);
        stored.put(1, ComicItem.builder().id(1).name("One").source("daily").sourceIdentifier("one").build());
        stored.put(2, ComicItem.builder().id(2).name("Two").source("daily").sourceIdentifier("two").build());

        assertThat(limitedService.detectMissingStarts(5)).isZero();

        verify(limited).detect(any());
    }

    @Test
    void detectMissingStartsStopsTheSourceAfterThreeBlockedInARow() throws IOException {
        StartDetector blocked = mock(StartDetector.class);
        when(blocked.detect(any())).thenThrow(new HttpStatusException("HTTP error fetching URL", 403, "https://daily.example/one"));
        StartDetectionService blockedService = servedBy(blocked);
        for (int i = 1; i <= 5; i++) {
            stored.put(i, ComicItem.builder().id(i).name("C" + i).source("daily").sourceIdentifier("c" + i).build());
        }

        assertThat(blockedService.detectStart(stored.get(1))).isEqualTo(DetectionOutcome.BLOCKED);
        assertThat(blockedService.detectMissingStarts(5)).isZero();

        // One from detectStart, then three before the run stops
        verify(blocked, times(4)).detect(any());
    }
}
