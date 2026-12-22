package org.stapledon.infrastructure.config;

import org.stapledon.api.dto.preference.PreferenceConfig;
import org.stapledon.api.dto.user.UserConfig;
import org.stapledon.common.service.ComicConfigurationService;

/**
 * Full configuration facade including user and preference config.
 * Extends ComicConfigurationService to include API-specific methods.
 *
 * This interface provides the complete set of configuration operations for the API layer,
 * while comic-engine depends only on the base ComicConfigurationService.
 */
public interface ConfigurationFacade extends ComicConfigurationService {
    /**
     * Loads the user configuration.
     */
    UserConfig loadUserConfig();

    /**
     * Saves the user configuration.
     */
    boolean saveUserConfig(UserConfig config);

    /**
     * Loads the preference configuration.
     */
    PreferenceConfig loadPreferenceConfig();

    /**
     * Saves the preference configuration.
     */
    boolean savePreferenceConfig(PreferenceConfig config);
}
