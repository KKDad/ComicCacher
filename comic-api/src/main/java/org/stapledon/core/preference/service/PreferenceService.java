package org.stapledon.core.preference.service;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.stapledon.api.dto.preference.PreferenceConfig;
import org.stapledon.api.dto.preference.UserPreference;
import org.stapledon.engine.management.ComicIdFreedEvent;
import org.stapledon.infrastructure.config.ConfigurationFacade;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Optional;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

/**
 * Each user's favorites, reading positions and display settings, kept in memory and in {@code preferences.json} through {@link ConfigurationFacade}.
 * Every method holds the lock until its change is saved, so no two changes overlap.
 */
@Slf4j
@ToString(onlyExplicitlyIncluded = true)
@Service
@RequiredArgsConstructor
public class PreferenceService {

    private final ConfigurationFacade configurationFacade;

    private PreferenceConfig preferenceConfig;

    /**
     * A user's preferences, created empty for a new user. Empty when they can't be read.
     */
    public synchronized Optional<UserPreference> getPreference(String username) {
        try {
            Optional<UserPreference> stored = Optional.ofNullable(preferences().getPreferences().get(username));
            if (stored.isPresent()) {
                return stored;
            }
            UserPreference created = UserPreference.builder().username(username).build();
            preferences().getPreferences().put(username, created);
            save(username);
            return Optional.of(created);
        } catch (Exception e) {
            log.error("Failed to get the preferences of {}", username, e);
            return Optional.empty();
        }
    }

    /**
     * Adds a comic to a user's favorites.
     */
    public synchronized Optional<UserPreference> addFavorite(String username, int comicId) {
        Optional<UserPreference> preference = getPreference(username);
        preference.filter(found -> !found.getFavoriteComics().contains(comicId)).ifPresent(found -> {
            found.getFavoriteComics().add(comicId);
            save(username);
        });
        return preference;
    }

    /**
     * Removes a comic from a user's favorites.
     */
    public Optional<UserPreference> removeFavorite(String username, int comicId) {
        return change(username, preference -> preference.getFavoriteComics().remove(Integer.valueOf(comicId)));
    }

    /**
     * Records the last strip of a comic a user read.
     */
    public Optional<UserPreference> updateLastRead(String username, int comicId, LocalDate date) {
        return change(username, preference -> preference.getLastReadDates().put(comicId, date));
    }

    /**
     * Replaces a user's display settings.
     */
    public Optional<UserPreference> updateDisplaySettings(String username, HashMap<String, Object> settings) {
        return change(username, preference -> preference.setDisplaySettings(settings));
    }

    /**
     * Drops a comic that is gone from everyone's favorites and reading positions. A failure is logged only: the comic is deleted either way.
     */
    @EventListener
    public synchronized void forgetComic(ComicIdFreedEvent event) {
        int comicId = event.comicId();
        try {
            long users = preferences().getPreferences().values().stream()
                    .filter(preference -> preference.getFavoriteComics().remove(Integer.valueOf(comicId)) | preference.getLastReadDates().remove(comicId) != null)
                    .count();
            if (users == 0) {
                return;
            }
            if (configurationFacade.savePreferenceConfig(preferences())) {
                log.info("Removed comic {} from the preferences of {} user(s)", comicId, users);
            } else {
                log.warn("Comic {} removed from the preferences of {} user(s), but not saved: it is back at the next restart", comicId, users);
            }
        } catch (Exception e) {
            log.error("Failed to remove comic {} from the preferences", comicId, e);
        }
    }

    /**
     * Drops everything kept for a username, so an account registered with it later starts empty. A failure is logged only.
     */
    public synchronized void forgetUser(String username) {
        try {
            if (preferences().getPreferences().remove(username) != null) {
                save(username);
            }
        } catch (Exception e) {
            log.error("Failed to remove the preferences of {}", username, e);
        }
    }

    private synchronized Optional<UserPreference> change(String username, Consumer<UserPreference> change) {
        Optional<UserPreference> preference = getPreference(username);
        preference.ifPresent(found -> {
            change.accept(found);
            save(username);
        });
        return preference;
    }

    // Under the lock
    private void save(String username) {
        if (!configurationFacade.savePreferenceConfig(preferences())) {
            log.warn("Preferences of {} not saved: the change is lost at the next restart", username);
        }
    }

    // Under the lock. A read failure propagates: keeping an empty config here would let the next save wipe every user's preferences
    private PreferenceConfig preferences() {
        if (preferenceConfig == null) {
            preferenceConfig = configurationFacade.loadPreferenceConfig();
        }
        return preferenceConfig;
    }
}
