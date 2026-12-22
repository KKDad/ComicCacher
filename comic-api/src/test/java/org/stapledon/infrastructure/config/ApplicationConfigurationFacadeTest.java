package org.stapledon.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.stapledon.api.dto.preference.PreferenceConfig;
import org.stapledon.api.dto.preference.UserPreference;
import org.stapledon.api.dto.user.User;
import org.stapledon.api.dto.user.UserConfig;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicConfig;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.util.GsonUtils;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

/**
 * What one facade saves, a new one (as after a restart) reads back. Failed reads are covered by {@link ConfigReadFailureTest}.
 */
class ApplicationConfigurationFacadeTest {

    @TempDir
    Path tempDir;

    @Test
    void readsBackSavedComics() {
        ComicConfig config = new ComicConfig();
        config.getItems().put(42, ComicItem.builder().id(42).name("Test Comic").newest(LocalDate.of(2024, 1, 15)).build());

        assertThat(newFacade().saveComicConfig(config)).isTrue();

        ComicItem comic = newFacade().loadComicConfig().getItems().get(42);
        assertThat(comic.getName()).isEqualTo("Test Comic");
        assertThat(comic.getNewest()).isEqualTo(LocalDate.of(2024, 1, 15));
    }

    @Test
    void readsBackSavedUsers() {
        UserConfig config = new UserConfig();
        config.getUsers().put("testuser", User.builder().username("testuser").roles(List.of("USER")).build());

        assertThat(newFacade().saveUserConfig(config)).isTrue();

        assertThat(newFacade().loadUserConfig().getUsers().get("testuser").getRoles()).containsExactly("USER");
    }

    @Test
    void readsBackSavedPreferences() {
        PreferenceConfig config = new PreferenceConfig();
        config.getPreferences().put("testuser", UserPreference.builder().username("testuser").favoriteComics(List.of(42)).build());

        assertThat(newFacade().savePreferenceConfig(config)).isTrue();

        assertThat(newFacade().loadPreferenceConfig().getPreferences().get("testuser").getFavoriteComics()).containsExactly(42);
    }

    private ApplicationConfigurationFacade newFacade() {
        CacheProperties properties = CacheProperties.builder()
                .location(tempDir.toString())
                .config("comics.json")
                .usersConfig("users.json")
                .preferencesConfig("preferences.json")
                .build();
        return new ApplicationConfigurationFacade(GsonUtils.createGsonBuilder().create(), properties, tempDir.toString());
    }
}
