package org.stapledon.metrics.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

/**
 * Configuration properties for metrics collection and persistence.
 */
@Getter
@ToString
@Builder
@AllArgsConstructor
@ConfigurationProperties(prefix = "comics.metrics")
public class MetricsProperties {

    private final boolean enabled;

    private final int historyRetentionDays;
}
