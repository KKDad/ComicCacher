package org.stapledon.api.resolver;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.model.ComicNotFoundException;
import org.stapledon.core.preference.service.PreferenceService;
import org.stapledon.engine.management.ComicRecordService;

import java.time.LocalDate;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

@ExtendWith(MockitoExtension.class)
class PreferenceResolverTest {

    @Mock
    private PreferenceService preferenceService;

    @Mock
    private ComicRecordService comicRecords;

    @Mock
    private UserDetails user;

    private PreferenceResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new PreferenceResolver(preferenceService, comicRecords, new ComicVisibility());
    }

    static Stream<Optional<Comic>> unsaveableComics() {
        return Stream.of(Optional.empty(), Optional.of(Comic.builder().id(7).name("Hidden").enabled(false).build()));
    }

    @ParameterizedTest
    @MethodSource("unsaveableComics")
    void addFavoriteRefusesAMissingOrHiddenComic(Optional<Comic> comic) {
        assertRefused(comic, (resolved, userDetails) -> resolved.addFavorite(userDetails, 7));
    }

    @ParameterizedTest
    @MethodSource("unsaveableComics")
    void updateLastReadRefusesAMissingOrHiddenComic(Optional<Comic> comic) {
        assertRefused(comic, (resolved, userDetails) -> resolved.updateLastRead(userDetails, 7, LocalDate.of(2026, 3, 15)));
    }

    private void assertRefused(Optional<Comic> comic, BiConsumer<PreferenceResolver, UserDetails> mutation) {
        when(comicRecords.getComic(7)).thenReturn(comic);

        assertThatThrownBy(() -> mutation.accept(resolver, user)).isInstanceOf(ComicNotFoundException.class);
        verifyNoInteractions(preferenceService);
    }
}
