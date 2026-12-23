package org.stapledon.engine.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadResult;
import org.stapledon.engine.management.StripDownloadService;
import org.stapledon.engine.storage.StripNumberIndexService;

/**
 * What is known about an indexed comic's strip numbers.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class NumberedStrips {

    private final StripDownloadService stripDownloads;
    private final StripNumberIndexService stripNumbers;

    /**
     * The comic's newest strip number. One that isn't known yet is found by downloading the latest strip, if the scan may use the network.
     */
    Optional<Integer> latest(Comic comic, BackfillScan scan) {
        Optional<Integer> known = Optional.ofNullable(comic.getLastStripNumber()).filter(number -> number > 0);
        if (known.isPresent()) {
            return known;
        }
        if (!scan.isNetworkAllowed()) {
            log.debug("Latest strip number for indexed comic '{}' is unknown; finding it needs a web request", comic.getName());
            return Optional.empty();
        }
        Optional<Integer> discovered = stripDownloads.downloadLatestStrip(comic)
                .filter(ComicDownloadResult::isSuccessful)
                .map(ComicDownloadResult::getStripNumber);
        discovered.ifPresentOrElse(number -> log.info("Discovered lastStripNumber={} for '{}'", number, comic.getName()),
                () -> log.warn("Could not auto-discover latest strip for '{}'", comic.getName()));
        return discovered;
    }

    /**
     * The numbers already downloaded, or empty when the index can't be read, which must not be taken for a comic with none.
     */
    Optional<Set<Integer>> stored(Comic comic) {
        return stripNumbers.isReadable(comic.getId(), comic.getName())
                ? Optional.of(stripNumbers.getDownloadedStripNumbers(comic.getId(), comic.getName()))
                : Optional.empty();
    }
}
