package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.engine.management.ComicIdFreedEvent;

/**
 * Says whether a daily comic's strip is on disk. With {@code batch.comic-backfill.remember-cached-strips}, strips already seen today are remembered, so
 * the repeated scans (each scheduled run's precondition, then the run's own scan) don't ask NFS about them again. This only decides which dates get
 * scanned; it never serves images. Only hits are kept, and it starts over each day.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StoredStripMemory {

    private final ComicStorageFacade storageFacade;
    private final BackfillConfigurationService config;
    private final Clock clock;

    private final Map<Integer, Set<LocalDate>> known = new ConcurrentHashMap<>();
    private volatile LocalDate knownOn;

    /**
     * Whether the comic's strip for this date is on disk. A remembered hit is trusted unless {@code verify} is set: then the disk is always checked, and a
     * remembered strip that has gone missing is logged and forgets the comic's entries.
     */
    boolean isStored(Comic comic, LocalDate date, boolean verify, BackfillScan scan) {
        if (!config.isRememberCachedStrips()) {
            scan.countDiskCheck();
            return storageFacade.stripExists(ComicIdentifier.from(comic), date);
        }
        startOverOnANewDay();
        Set<LocalDate> dates = known.computeIfAbsent(comic.getId(), _ -> ConcurrentHashMap.newKeySet());
        boolean remembered = dates.contains(date);
        if (remembered && !verify) {
            scan.countRememberedHit();
            return true;
        }
        scan.countDiskCheck();
        boolean onDisk = storageFacade.stripExists(ComicIdentifier.from(comic), date);
        if (onDisk) {
            dates.add(date);
        } else if (remembered) {
            scan.countMismatch();
            int forgotten = dates.size();
            known.remove(comic.getId());
            log.warn("Backfill cached-strip memory was wrong: {} (id {}) {} was remembered as on disk but is missing; forgetting all {} remembered strips for this comic",
                    comic.getName(), comic.getId(), date, forgotten);
        }
        return onDisk;
    }

    /**
     * Forgets which strips a comic that is gone had on disk.
     */
    @EventListener
    public void forgetComic(ComicIdFreedEvent event) {
        known.remove(event.comicId());
    }

    /**
     * Logs what a scan checked, at INFO for a run's own scan.
     */
    void logSummary(BackfillScan scan) {
        String message = "Backfill scan: {} dates checked on disk, {} skipped as remembered on disk, {} memory mismatches (memory {}: {} strips across {} comics)";
        Object[] args = {scan.diskChecks(), scan.rememberedHits(), scan.mismatches(), config.isRememberCachedStrips() ? "on" : "off", rememberedStrips(), known.size()};
        if (scan.isNetworkAllowed()) {
            log.info(message, args);
        } else {
            log.debug(message, args);
        }
    }

    private int rememberedStrips() {
        return known.values().stream().mapToInt(Set::size).sum();
    }

    private synchronized void startOverOnANewDay() {
        LocalDate today = LocalDate.now(clock);
        if (today.equals(knownOn)) {
            return;
        }
        if (knownOn != null) {
            log.info("Backfill cached-strip memory reset for {}: forgot {} strips across {} comics remembered on {}", today, rememberedStrips(), known.size(), knownOn);
        }
        known.clear();
        knownOn = today;
    }
}
