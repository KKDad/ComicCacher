package org.stapledon.common.dto;

import java.util.Map;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A comic's storage use, from a storage scan.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
@Builder
public class ComicStorageMetrics {
    private String comicName;
    private long storageBytes;
    private int imageCount;
    private double averageImageSize;
    private Map<String, Long> storageByYear;
    private Map<String, Integer> imageCountByYear;
}
