package org.stapledon.api.dto.health;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * DTO for build-related information.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@ToString(onlyExplicitlyIncluded = true)
public class BuildInfo {

    @ToString.Include private String name;

    private String artifact;

    private String group;

    @ToString.Include private String version;

    private String buildTime;

    private String gitBranch;

    private String gitCommit;

    private String javaVersion;
}