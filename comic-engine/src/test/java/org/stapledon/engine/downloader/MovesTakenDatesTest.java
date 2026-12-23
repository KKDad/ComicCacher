package org.stapledon.engine.downloader;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

/**
 * Which numbered sources keep two strips of one date, by moving one of them to an earlier day.
 */
class MovesTakenDatesTest {

    static Stream<Arguments> sources() {
        return Stream.of(
                arguments(FreefallDownloaderStrategy.class, true),
                arguments(GirlsWithSlingshotsDownloaderStrategy.class, true),
                arguments(QuestionableContentDownloaderStrategy.class, true),
                arguments(TheOatmealDownloaderStrategy.class, true),
                arguments(XkcdDownloaderStrategy.class, true),
                // Their numbers are worked out from the dates, so no two strips share one
                arguments(SchlockMercenaryDownloaderStrategy.class, false),
                arguments(WildeLifeDownloaderStrategy.class, false));
    }

    @ParameterizedTest
    @MethodSource("sources")
    void movesAStripWhereTwoCanShareADate(Class<? extends IndexedComicDownloaderStrategy> strategy, boolean moves) {
        assertThat(mock(strategy, CALLS_REAL_METHODS).movesTakenDates()).isEqualTo(moves);
    }
}
