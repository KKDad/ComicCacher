package org.stapledon.core.preference.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.stapledon.api.dto.preference.PreferenceConfig;
import org.stapledon.api.dto.preference.UserPreference;
import org.stapledon.engine.management.ComicIdFreedEvent;
import org.stapledon.infrastructure.config.ConfigurationFacade;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

@ExtendWith(MockitoExtension.class)
class PreferenceServiceTest {

    private static final LocalDate READ_ON = LocalDate.of(2026, 12, 20);

    @Mock
    private ConfigurationFacade configurationFacade;

    private final PreferenceConfig stored = new PreferenceConfig();
    private PreferenceService service;

    @BeforeEach
    void setUp() {
        stored.getPreferences().put("reader", UserPreference.builder()
                .username("reader")
                .favoriteComics(new ArrayList<>(List.of(1, 2)))
                .lastReadDates(new HashMap<>(Map.of(1, READ_ON)))
                .build());
        service = new PreferenceService(configurationFacade);
    }

    static Stream<Function<PreferenceService, Optional<UserPreference>>> changes() {
        return Stream.of(
                service -> service.addFavorite("reader", 3),
                service -> service.removeFavorite("reader", 1),
                service -> service.updateLastRead("reader", 2, READ_ON),
                service -> service.updateDisplaySettings("reader", new HashMap<>(Map.of("theme", "dark"))));
    }

    @ParameterizedTest
    @MethodSource("changes")
    void savesEachChange(Function<PreferenceService, Optional<UserPreference>> change) {
        when(configurationFacade.loadPreferenceConfig()).thenReturn(stored);
        when(configurationFacade.savePreferenceConfig(stored)).thenReturn(true);

        assertThat(change.apply(service)).containsSame(stored.getPreferences().get("reader"));

        verify(configurationFacade).savePreferenceConfig(stored);
    }

    @ParameterizedTest
    @MethodSource("changes")
    void anUnreadableFileIsNeverOverwritten(Function<PreferenceService, Optional<UserPreference>> change) {
        when(configurationFacade.loadPreferenceConfig()).thenThrow(new UncheckedIOException(new IOException("NFS is away")));

        assertThat(change.apply(service)).isEmpty();

        verify(configurationFacade, never()).savePreferenceConfig(any());
    }

    @Test
    void appliesTheChanges() {
        when(configurationFacade.loadPreferenceConfig()).thenReturn(stored);

        changes().forEach(change -> change.apply(service));

        UserPreference reader = stored.getPreferences().get("reader");
        assertThat(reader.getFavoriteComics()).containsExactly(2, 3);
        assertThat(reader.getLastReadDates()).containsOnly(Map.entry(1, READ_ON), Map.entry(2, READ_ON));
        assertThat(reader.getDisplaySettings()).containsOnly(Map.entry("theme", "dark"));
    }

    @Test
    void aComicThatIsGoneIsDroppedForEveryoneInOneSave() {
        stored.getPreferences().put("other", UserPreference.builder().username("other").favoriteComics(new ArrayList<>(List.of(1))).build());
        when(configurationFacade.loadPreferenceConfig()).thenReturn(stored);
        when(configurationFacade.savePreferenceConfig(stored)).thenReturn(true);

        service.forgetComic(new ComicIdFreedEvent(1));

        assertThat(stored.getPreferences().get("reader").getFavoriteComics()).containsExactly(2);
        assertThat(stored.getPreferences().get("reader").getLastReadDates()).isEmpty();
        assertThat(stored.getPreferences().get("other").getFavoriteComics()).isEmpty();
        verify(configurationFacade).savePreferenceConfig(stored);
    }

    @Test
    void nothingIsSavedForAComicNobodyKept() {
        when(configurationFacade.loadPreferenceConfig()).thenReturn(stored);

        service.forgetComic(new ComicIdFreedEvent(99));

        verify(configurationFacade, never()).savePreferenceConfig(any());
    }

    @Test
    void anUnreadableFileDoesntFailTheDelete() {
        when(configurationFacade.loadPreferenceConfig()).thenThrow(new UncheckedIOException(new IOException("NFS is away")));

        assertThatCode(() -> service.forgetComic(new ComicIdFreedEvent(1))).doesNotThrowAnyException();
    }

    @Test
    void aForgottenUserStartsAgainEmpty() {
        when(configurationFacade.loadPreferenceConfig()).thenReturn(stored);
        when(configurationFacade.savePreferenceConfig(stored)).thenReturn(true);

        service.forgetUser("reader");
        service.forgetUser("nobody");

        verify(configurationFacade).savePreferenceConfig(stored);
        assertThat(service.getPreference("reader")).get().extracting(UserPreference::getFavoriteComics).isEqualTo(List.of());
    }

    @Test
    void anUnreadableFileDoesntFailForgettingAUser() {
        when(configurationFacade.loadPreferenceConfig()).thenThrow(new UncheckedIOException(new IOException("NFS is away")));

        assertThatCode(() -> service.forgetUser("reader")).doesNotThrowAnyException();
    }

    @Test
    void aFavoriteIsAddedOnce() {
        when(configurationFacade.loadPreferenceConfig()).thenReturn(stored);

        assertThat(service.addFavorite("reader", 1)).get().extracting(UserPreference::getFavoriteComics).isEqualTo(List.of(1, 2));

        verify(configurationFacade, never()).savePreferenceConfig(any());
    }

    @Test
    void aNewUserStartsWithEmptyPreferences() {
        when(configurationFacade.loadPreferenceConfig()).thenReturn(stored);
        when(configurationFacade.savePreferenceConfig(stored)).thenReturn(true);

        UserPreference created = service.getPreference("newcomer").orElseThrow();

        assertThat(created.getUsername()).isEqualTo("newcomer");
        assertThat(created.getFavoriteComics()).isEmpty();
        assertThat(created.getLastReadDates()).isEmpty();
        assertThat(created.getDisplaySettings()).isEmpty();
        assertThat(stored.getPreferences()).containsKeys("reader", "newcomer");
    }
}
