package org.stapledon.engine.promotion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.PromotionArchives.ArchiveManifest;
import org.stapledon.common.dto.PromotionManifest;
import org.stapledon.common.dto.StripImage;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.engine.batch.ArchiveBackfillService;
import org.stapledon.engine.batch.BackfillState.ArchiveState;
import org.stapledon.engine.batch.BackfillStateService;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.storage.StripNumberIndexService;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

class PromotionSourceServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 10, 1);

    private ArchiveBackfillService archives;
    private BackfillStateService backfillState;
    private DownloaderFacade downloaderFacade;
    private StripNumberIndexService stripNumbers;
    private ComicRecordService comicRecords;
    private ComicStorageFacade storageFacade;
    private PromotionSourceService service;

    @BeforeEach
    void setUp() {
        archives = mock(ArchiveBackfillService.class);
        backfillState = mock(BackfillStateService.class);
        downloaderFacade = mock(DownloaderFacade.class);
        stripNumbers = mock(StripNumberIndexService.class);
        comicRecords = mock(ComicRecordService.class);
        storageFacade = mock(ComicStorageFacade.class);
        service = new PromotionSourceService(archives, backfillState, comicRecords, storageFacade, downloaderFacade, stripNumbers, 7);

        Comic garfield = Comic.builder().id(1).name("Garfield").source("gocomics").sourceIdentifier("garfield").build();
        Comic hidden = Comic.builder().id(2).name("Hidden").source("comicskingdom").sourceIdentifier("hidden").enabled(false).build();
        Comic noSource = Comic.builder().id(3).name("Local").build();
        when(comicRecords.getAllComics()).thenReturn(List.of(garfield, hidden, noSource));
        when(storageFacade.getAvailableDates(argThat(id -> id != null && id.getId() == 1)))
                .thenReturn(List.of(DAY.minusDays(30), DAY.minusDays(1), DAY));
        when(storageFacade.getAvailableDates(argThat(id -> id != null && id.getId() == 2))).thenReturn(List.of(DAY));
    }

    @Test
    void manifest_listsDatesInRange_includingDisabledComics() {
        PromotionManifest manifest = service.manifest(DAY.minusDays(6), DAY, null, null);

        assertThat(manifest.comics()).containsExactly(
                new PromotionManifest.ComicManifest("gocomics", "garfield", "Garfield", List.of(DAY.minusDays(1), DAY)),
                new PromotionManifest.ComicManifest("comicskingdom", "hidden", "Hidden", List.of(DAY)));
    }

    @Test
    void manifest_filtersBySourceAndIdentifier() {
        assertThat(service.manifest(DAY, DAY, "comicskingdom", null).comics()).extracting(PromotionManifest.ComicManifest::name).containsExactly("Hidden");
        assertThat(service.manifest(DAY, DAY, "gocomics", "garfield").comics()).extracting(PromotionManifest.ComicManifest::name).containsExactly("Garfield");
        assertThat(service.manifest(DAY, DAY, "gocomics", "hidden").comics()).isEmpty();
    }

    @Test
    void manifest_refusesBadRanges() {
        assertThatThrownBy(() -> service.manifest(DAY.minusDays(7), DAY, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.manifest(DAY, DAY.minusDays(1), null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(service.manifest(DAY.minusDays(6), DAY, null, null).comics()).isNotEmpty();
    }

    @Test
    void strip_findsTheComicBySourceAndIdentifier() {
        ImageDto image = ImageDto.builder().mimeType("image/png").imageData("AQID").build();
        when(storageFacade.getStrip(argThat(id -> id != null && id.getId() == 1), eq(DAY))).thenReturn(Optional.of(image));

        assertThat(service.strip("gocomics", "garfield", DAY)).contains(image);
        assertThat(service.strip("comicskingdom", "garfield", DAY)).isEmpty();
        assertThat(service.strip("gocomics", "nobody", DAY)).isEmpty();
        when(storageFacade.getStrip(any(), eq(DAY.minusDays(1)))).thenReturn(Optional.empty());
        assertThat(service.strip("gocomics", "garfield", DAY.minusDays(1))).isEmpty();
    }

    @Test
    void archives_listEveryStripOfTheCompleteOnes() {
        Comic daily = Comic.builder().id(1).name("Daily").source("kevinandkell").sourceIdentifier("daily").build();
        Comic numbered = Comic.builder().id(2).name("Numbered").source("xkcd").sourceIdentifier("numbered").build();
        Comic underway = Comic.builder().id(4).name("Underway").source("freefall").sourceIdentifier("underway").build();
        Comic notWanted = Comic.builder().id(5).name("Not wanted").source("gocomics").sourceIdentifier("no").build();
        when(comicRecords.getAllComics()).thenReturn(List.of(daily, numbered, underway, notWanted));
        when(archives.isWanted(any())).thenAnswer(call -> call.getArgument(0) != notWanted);
        when(backfillState.completedArchive(daily)).thenReturn(Optional.of(new ArchiveState(null, "2026-09-01", "2026-09-30")));
        when(backfillState.completedArchive(numbered)).thenReturn(Optional.of(new ArchiveState(null, "1", "3")));
        when(downloaderFacade.isIndexedSource("xkcd")).thenReturn(true);
        when(stripNumbers.getDownloadedStripNumbers(2, "Numbered")).thenReturn(Set.of(3, 1));

        assertThat(service.archives().archives()).containsExactly(
                new ArchiveManifest("kevinandkell", "daily", "Daily", true, "2026-09-01", "2026-09-30", List.of(DAY.minusDays(30), DAY.minusDays(1), DAY), List.of()),
                new ArchiveManifest("xkcd", "numbered", "Numbered", true, "1", "3", List.of(DAY), List.of(1, 3)),
                new ArchiveManifest("freefall", "underway", "Underway", false, null, null, List.of(), List.of()));
    }

    @Test
    void extraImage_comesWithItsAltText() {
        ImageDto info = ImageDto.builder().extraImages(List.of(new StripImage(10, 20, "Second"))).build();
        when(storageFacade.getStripInfo(any(), eq(DAY))).thenReturn(Optional.of(info));
        when(storageFacade.getStripImage(any(), eq(DAY), eq(2))).thenReturn(Optional.of(ImageDto.builder().imageData("AQID").build()));
        when(storageFacade.getStrip(any(), eq(DAY))).thenReturn(Optional.of(ImageDto.builder().imageData("AQID").build()));

        assertThat(service.strip("gocomics", "garfield", DAY)).get().extracting(ImageDto::getExtraImages).isEqualTo(info.getExtraImages());
        assertThat(service.extraImage("gocomics", "garfield", DAY, 2)).get().extracting(ImageDto::getAltText).isEqualTo("Second");
        assertThat(service.extraImage("gocomics", "garfield", DAY, 1)).isEmpty();
        assertThat(service.extraImage("gocomics", "garfield", DAY, 3)).isEmpty();
        assertThat(service.extraImage("gocomics", "nobody", DAY, 2)).isEmpty();
    }
}
