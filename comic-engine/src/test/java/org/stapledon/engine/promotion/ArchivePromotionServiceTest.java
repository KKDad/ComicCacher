package org.stapledon.engine.promotion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.PromotionArchives.ArchiveManifest;
import org.stapledon.common.dto.PromotionArchives;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.batch.BackfillConfigurationService;
import org.stapledon.engine.batch.BackfillOutcome;
import org.stapledon.engine.batch.BackfillState.ArchiveState;
import org.stapledon.engine.batch.BackfillStateService;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.promotion.ArchivePromotionService.ArchivePromotionResult;
import org.stapledon.engine.source.ComicSource;
import org.stapledon.engine.source.SourceRegistry;
import org.stapledon.engine.storage.StripNumberIndexService;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.UnaryOperator;

class ArchivePromotionServiceTest {

    private static final LocalDate FIRST = LocalDate.of(2026, 9, 1);
    private static final ZoneId ZONE = ZoneId.of("America/Toronto");

    @TempDir
    private Path tempDir;

    private final ComicStorageFacade storage = mock(ComicStorageFacade.class);
    private final DevInstance dev = mock(DevInstance.class);
    private final DevPromotionService promotion = mock(DevPromotionService.class);
    private final SourceRegistry sources = mock(SourceRegistry.class);
    private final StripNumberIndexService stripNumbers = mock(StripNumberIndexService.class);
    private final Set<LocalDate> stored = new TreeSet<>();
    private final List<LocalDate> asked = new ArrayList<>();

    private Comic comic = Comic.builder().id(7).name("Freefall").source("freefall").sourceIdentifier("freefall").active(true).build();
    private BackfillStateService state;
    private BackfillOutcome answer = BackfillOutcome.SAVED;

    @BeforeEach
    void setUp() {
        ComicSource archived = mock(ComicSource.class);
        when(archived.archiveAvailable()).thenReturn(true);
        when(sources.find("freefall")).thenReturn(Optional.of(archived));
        when(dev.isConfigured()).thenReturn(true);
        when(storage.getAvailableDates(any())).thenAnswer(_ -> List.copyOf(stored));
        when(promotion.copyStrip(any(), any())).thenAnswer(call -> {
            asked.add(call.getArgument(1));
            if (answer == BackfillOutcome.SAVED) {
                stored.add(call.getArgument(1));
            }
            return Optional.ofNullable(answer);
        });
        state = state("2026-10-01T11:00:00Z");
    }

    @Test
    void copiesANumberedArchiveNewestFirstAndCompletesIt() {
        stored.add(FIRST.plusDays(1));
        listed(archive("1", "3", List.of(1, 2, 3)));

        assertThat(service(10).promote(null, null)).isEqualTo(new ArchivePromotionResult(2, 0));

        assertThat(asked).containsExactly(FIRST.plusDays(2), FIRST);
        verify(promotion).updateDateRange(7, FIRST, FIRST.plusDays(2));
        verify(stripNumbers).addStripNumbersToIndex(7, "Freefall", List.of(1, 2, 3));
        assertThat(comic.getFullArchive()).isTrue();
        assertThat(comic.getFirstStripNumber()).isEqualTo(1);
        assertThat(comic.getLastStripNumber()).isEqualTo(3);
        assertThat(state.completedArchive(comic)).get().extracting(ArchiveState::getStart, ArchiveState::getThrough).containsExactly("1", "3");

        assertThat(service(10).promote(null, null)).isEqualTo(new ArchivePromotionResult(0, 0));
        assertThat(asked).hasSize(2);
    }

    @Test
    void continuesADailyArchiveOnTheNextRun() {
        listed(archive(FIRST.toString(), "2026-09-20", List.of()));

        assertThat(service(2).promote("freefall", 7)).isEqualTo(new ArchivePromotionResult(2, 0));
        assertThat(state.completedArchive(comic)).isEmpty();
        assertThat(service(2).promote("freefall", 7)).isEqualTo(new ArchivePromotionResult(1, 0));

        assertThat(comic.getSourceStartDate()).isEqualTo(FIRST);
        assertThat(state.completedArchive(comic)).get().extracting(ArchiveState::getThrough).isEqualTo("2026-09-20");
        verify(stripNumbers, never()).addStripNumbersToIndex(anyInt(), any(), any());
    }

    @Test
    void keepsAnEarlierStartKnownHere() {
        comic.setSourceStartDate(FIRST.minusYears(1));
        listed(archive(FIRST.toString(), "2026-09-20", List.of()));

        service(10).promote(null, null);

        assertThat(comic.getSourceStartDate()).isEqualTo(FIRST.minusYears(1));
        assertThat(state.completedArchive(comic)).get().extracting(ArchiveState::getStart).isEqualTo("2025-09-01");
    }

    @Test
    void duplicatesDoNotKeepAnArchiveOpen() {
        answer = BackfillOutcome.DUPLICATE;
        listed(archive("1", "3", List.of(1, 2, 3)));

        assertThat(service(10).promote(null, null)).isEqualTo(new ArchivePromotionResult(0, 0));
        assertThat(state.completedArchive(comic)).isPresent();
    }

    @ParameterizedTest
    @EnumSource(value = BackfillOutcome.class, names = {"UNAVAILABLE", "NOT_SAVED"})
    void completesOnceAStripThatCannotBeCopiedIsGivenUp(BackfillOutcome failure) {
        answer = failure;
        listed(archive("1", "3", List.of(1, 2, 3)));

        assertThat(service(10).promote(null, null)).isEqualTo(new ArchivePromotionResult(0, 3));
        assertThat(state.completedArchive(comic)).isEmpty();

        state = state("2026-10-02T11:00:00Z");
        service(10).promote(null, null);
        service(10).promote(null, null);
        assertThat(asked).hasSize(6);
        assertThat(state.completedArchive(comic)).isPresent();
        assertThat(state.archiveGivenUpCount(comic)).isEqualTo(3);
    }

    @Test
    void stopsWhenDevGoesDownWithoutHoldingItAgainstTheStrips() {
        answer = BackfillOutcome.ERROR;
        listed(new ArchiveManifest("freefall", "freefall", "Freefall", true, "1", "5", FIRST.datesUntil(FIRST.plusDays(5)).toList(), List.of(1, 2, 3, 4, 5)));

        assertThat(service(10).promote(null, null)).isEqualTo(new ArchivePromotionResult(0, 3));
        assertThat(asked).hasSize(3);

        answer = BackfillOutcome.SAVED;
        assertThat(service(10).promote(null, null)).isEqualTo(new ArchivePromotionResult(5, 0));
    }

    @Test
    void stopsWithADeletedComic() {
        answer = null;
        listed(archive("1", "3", List.of(1, 2, 3)));

        assertThat(service(10).promote(null, null)).isEqualTo(new ArchivePromotionResult(0, 0));
        verify(promotion, times(1)).copyStrip(any(), any());
        assertThat(state.completedArchive(comic)).isEmpty();
    }

    @Test
    void waitsForAnArchiveThatIsNotCompleteOnDev() {
        listed(new ArchiveManifest("freefall", "freefall", "Freefall", false, null, null, List.of(), List.of()));

        service(10).promote(null, null);

        assertThat(comic.getFullArchive()).isTrue();
        assertThat(asked).isEmpty();
        assertThat(state.completedArchive(comic)).isEmpty();
    }

    @Test
    void switchesOffWhatDevDoesNotArchive() {
        listed();

        service(10).promote(null, null);

        assertThat(comic.getFullArchive()).isFalse();
    }

    @Test
    void copiesNothingFromADevThatDoesNotServeArchivesYet() {
        when(dev.archives()).thenReturn(Optional.empty());

        assertThat(service(10).promote(null, null)).isEqualTo(new ArchivePromotionResult(0, 0));
        assertThat(comic.getFullArchive()).isNull();
    }

    @Test
    void asksDevForNothingWithoutAComicThatMatches() {
        service(10).promote("gocomics", null);
        service(10).promote(null, 99);
        when(dev.isConfigured()).thenReturn(false);
        service(10).promote(null, null);

        verify(dev, never()).archives();
    }

    private void listed(ArchiveManifest... archives) {
        when(dev.archives()).thenReturn(Optional.of(new PromotionArchives(List.of(archives))));
    }

    private static ArchiveManifest archive(String start, String through, List<Integer> numbers) {
        return new ArchiveManifest("freefall", "freefall", "Freefall", true, start, through, FIRST.datesUntil(FIRST.plusDays(3)).toList(), numbers);
    }

    private BackfillStateService state(String now) {
        CacheProperties cache = CacheProperties.builder().location(tempDir.toString()).build();
        return new BackfillStateService(cache, GsonUtils.createGson(), BackfillConfigurationService.builder().giveUpAfter(2).build(), Clock.fixed(Instant.parse(now), ZONE));
    }

    private ArchivePromotionService service(int maxPerRun) {
        ComicRecordService comics = mock(ComicRecordService.class);
        when(comics.getAllComics()).thenAnswer(_ -> List.of(comic));
        when(comics.updateComic(eq(7), any())).thenAnswer(call -> {
            comic = call.<UnaryOperator<Comic>>getArgument(1).apply(comic);
            return Optional.of(comic);
        });
        when(comics.writeToFolder(eq(7), any())).thenAnswer(call -> Optional.of(call.<Function<Comic, Object>>getArgument(1).apply(comic)));
        return new ArchivePromotionService(state, comics, storage, dev, promotion, sources, stripNumbers, maxPerRun);
    }
}
