package org.stapledon.engine.promotion;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.PromotionArchives;
import org.stapledon.common.dto.PromotionArchives.ArchiveManifest;
import org.stapledon.common.dto.PromotionManifest;
import org.stapledon.common.dto.StripImage;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.engine.batch.ArchiveBackfillService;
import org.stapledon.engine.batch.BackfillStateService;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.storage.StripNumberIndexService;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;

/**
 * The serving side of promotion: lists the strips this instance has for a date range and hands out each one, for another instance's
 * {@link DevPromotionService} to copy. Reads only; disabled comics are included, since their strips are still on disk.
 */
@Slf4j
@Service
public class PromotionSourceService {

    private final ArchiveBackfillService archives;
    private final BackfillStateService backfillState;
    private final ComicRecordService comicRecords;
    private final ComicStorageFacade storageFacade;
    private final DownloaderFacade downloaderFacade;
    private final StripNumberIndexService stripNumbers;
    private final int maxDays;

    public PromotionSourceService(ArchiveBackfillService archives, BackfillStateService backfillState, ComicRecordService comicRecords,
            ComicStorageFacade storageFacade, DownloaderFacade downloaderFacade, StripNumberIndexService stripNumbers,
            @Value("${comics.promotion.max-days:7}") int maxDays) {
        this.archives = archives;
        this.backfillState = backfillState;
        this.comicRecords = comicRecords;
        this.storageFacade = storageFacade;
        this.downloaderFacade = downloaderFacade;
        this.stripNumbers = stripNumbers;
        this.maxDays = maxDays;
    }

    /**
     * Lists every comic with a strip between {@code from} and {@code to} (inclusive), optionally only one source or one comic. Throws
     * IllegalArgumentException when the range is reversed or longer than {@code comics.promotion.max-days}.
     */
    public PromotionManifest manifest(LocalDate from, LocalDate to, String source, String sourceIdentifier) {
        checkRange(from, to, maxDays);
        List<PromotionManifest.ComicManifest> comics = new ArrayList<>();
        for (Comic comic : comicRecords.getAllComics()) {
            if (comic.getSource() == null || comic.getSourceIdentifier() == null
                    || source != null && !source.equals(comic.getSource())
                    || sourceIdentifier != null && !sourceIdentifier.equals(comic.getSourceIdentifier())) {
                continue;
            }
            List<LocalDate> dates = storageFacade.getAvailableDates(ComicIdentifier.from(comic)).stream()
                    .filter(date -> !date.isBefore(from) && !date.isAfter(to))
                    .toList();
            if (!dates.isEmpty()) {
                comics.add(new PromotionManifest.ComicManifest(comic.getSource(), comic.getSourceIdentifier(), comic.getName(), dates));
            }
        }
        log.debug("Promotion manifest {} to {}: {} comics", from, to, comics.size());
        return new PromotionManifest(from, to, comics);
    }

    /**
     * Lists the comics whose full archive is wanted here. Those whose archive is complete come with every strip stored.
     */
    public PromotionArchives archives() {
        return new PromotionArchives(comicRecords.getAllComics().stream()
                .filter(comic -> comic.getSource() != null && comic.getSourceIdentifier() != null && archives.isWanted(comic))
                .map(this::archive)
                .toList());
    }

    private ArchiveManifest archive(Comic comic) {
        return backfillState.completedArchive(comic)
                .map(done -> new ArchiveManifest(comic.getSource(), comic.getSourceIdentifier(), comic.getName(), true, done.getStart(), done.getThrough(),
                        storageFacade.getAvailableDates(ComicIdentifier.from(comic)), stripNumbers(comic)))
                .orElseGet(() -> new ArchiveManifest(comic.getSource(), comic.getSourceIdentifier(), comic.getName(), false, null, null, List.of(), List.of()));
    }

    private List<Integer> stripNumbers(Comic comic) {
        return downloaderFacade.isIndexedSource(comic.getSource())
                ? stripNumbers.getDownloadedStripNumbers(comic.getId(), comic.getName()).stream().sorted().toList()
                : List.of();
    }

    /**
     * The strip (its first image, its transcript and alt text, and what its other images are) of the comic with this source and identifier on this
     * date, if it is on disk.
     */
    public Optional<ImageDto> strip(String source, String sourceIdentifier, LocalDate date) {
        return find(source, sourceIdentifier).flatMap(id -> storageFacade.getStrip(id, date).map(strip -> {
            strip.setExtraImages(extraImages(id, date));
            return strip;
        }));
    }

    /**
     * One of a strip's images after the first, by its number counted from 1, with its alt text.
     */
    public Optional<ImageDto> extraImage(String source, String sourceIdentifier, LocalDate date, int number) {
        return find(source, sourceIdentifier).flatMap(id -> {
            List<StripImage> extraImages = extraImages(id, date);
            if (number < 2 || number > extraImages.size() + 1) {
                return Optional.empty();
            }
            return storageFacade.getStripImage(id, date, number).map(image -> {
                image.setAltText(extraImages.get(number - 2).altText());
                return image;
            });
        });
    }

    private List<StripImage> extraImages(ComicIdentifier id, LocalDate date) {
        return storageFacade.getStripInfo(id, date).map(ImageDto::getExtraImages).orElse(List.of());
    }

    private Optional<ComicIdentifier> find(String source, String sourceIdentifier) {
        return comicRecords.getAllComics().stream()
                .filter(comic -> Objects.equals(source, comic.getSource()) && Objects.equals(sourceIdentifier, comic.getSourceIdentifier()))
                .findFirst()
                .map(ComicIdentifier::from);
    }

    /**
     * Rejects a reversed range or one covering more than {@code maxDays} days.
     */
    static void checkRange(LocalDate from, LocalDate to, int maxDays) {
        if (from == null || to == null || to.isBefore(from)) {
            throw new IllegalArgumentException("from and to are required, and to may not be before from");
        }
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        if (days > maxDays) {
            throw new IllegalArgumentException("The range covers " + days + " days; at most " + maxDays + " are allowed");
        }
    }
}
