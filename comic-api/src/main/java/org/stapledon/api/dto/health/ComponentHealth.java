package org.stapledon.api.dto.health;

import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * DTO for component health status.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ToString(onlyExplicitlyIncluded = true)
public class ComponentHealth {

    @ToString.Include private HealthStatus.Status status;

    private Map<String, Object> details;

    private String message;
}