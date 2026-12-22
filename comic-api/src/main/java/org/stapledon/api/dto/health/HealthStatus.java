package org.stapledon.api.dto.health;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * DTO for system health status
 * Contains overall system health information and component-specific metrics.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ToString(onlyExplicitlyIncluded = true)
public class HealthStatus {

    @ToString.Include
    private Status status;

    private OffsetDateTime timestamp;

    /**
     * Application uptime in milliseconds.
     */
    private long uptime;

    private BuildInfo buildInfo;

    private SystemResources systemResources;

    private CacheStatus cacheStatus;

    private Map<String, ComponentHealth> components;

    /**
     * Possible health statuses.
     */
    public enum Status {
        UP,
        DEGRADED,
        DOWN
    }
}