package org.stapledon.common.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * The comics whose full archive one instance fetches, which another instance reads to copy the complete ones (dev to prod).
 */
public record PromotionArchives(List<ArchiveManifest> archives) {

    /**
     * One comic's archive. Until it is complete, {@code start} and {@code through} are null and the lists empty. {@code start} and {@code through} are
     * dates, or strip numbers for a numbered comic, and only a numbered comic has {@code stripNumbers}: the numbers of the strips in {@code dates}.
     */
    public record ArchiveManifest(
            String source,
            String sourceIdentifier,
            String name,
            boolean complete,
            String start,
            String through,
            List<LocalDate> dates,
            List<Integer> stripNumbers
    ) {
    }
}
