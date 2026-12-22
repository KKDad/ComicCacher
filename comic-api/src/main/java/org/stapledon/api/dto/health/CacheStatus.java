package org.stapledon.api.dto.health;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * DTO for cache status information.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@ToString(onlyExplicitlyIncluded = true)
public class CacheStatus {

    @ToString.Include private int totalComics;

    @ToString.Include private int totalImages;

    private long totalStorageBytes;

    // Paths of the oldest and newest image
    private String oldestImage;

    private String newestImage;

    private String cacheLocation;
}