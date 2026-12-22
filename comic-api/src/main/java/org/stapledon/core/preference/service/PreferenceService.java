package org.stapledon.core.preference.service;

import org.stapledon.api.dto.preference.UserPreference;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Optional;

public interface PreferenceService {

    /**
     * Get user preferences by username.
     */
    Optional<UserPreference> getPreference(String username);

    /**
     * Add a comic to user's favorites.
     */
    Optional<UserPreference> addFavorite(String username, int comicId);

    /**
     * Remove a comic from user's favorites.
     */
    Optional<UserPreference> removeFavorite(String username, int comicId);

    /**
     * Update last read date for a comic.
     */
    Optional<UserPreference> updateLastRead(String username, int comicId, LocalDate date);

    /**
     * Update display settings for a user.
     */
    Optional<UserPreference> updateDisplaySettings(String username, HashMap<String, Object> settings);
}