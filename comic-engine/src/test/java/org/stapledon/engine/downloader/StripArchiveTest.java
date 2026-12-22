package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.NavigableMap;
import java.util.TreeMap;

@ExtendWith(MockitoExtension.class)
class StripArchiveTest {

    private static final LocalDate OLDER = LocalDate.of(2026, 12, 18);
    private static final LocalDate NEWEST = LocalDate.of(2026, 12, 21);
    private static final Instant NOW = Instant.parse("2026-12-22T12:00:00Z");

    @Mock
    private Clock clock;

    private int reads;

    @ParameterizedTest(name = "kept {0} min, asked for {1} after {2} min: read {3} time(s)")
    @CsvSource({
        "60, 2026-12-18, 59, 1",
        // A date with no strip that is older than the newest listed can't appear later
        "60, 2026-12-19, 59, 1",
        "60, 2026-12-18, 60, 2",
        "60, 2026-12-22, 1, 2",
        "0, 2026-12-18, 1, 2"
    })
    void readsTheListAgainOnlyWhenTheRememberedOneCannotAnswer(int keptMinutes, LocalDate second, int minutesLater, int expectedReads) throws IOException {
        StripArchive<String> archive = archive(Duration.ofMinutes(keptMinutes));
        when(clock.instant()).thenReturn(NOW);
        archive.find(OLDER);
        when(clock.instant()).thenReturn(NOW.plus(Duration.ofMinutes(minutesLater)));

        archive.find(second);

        assertThat(reads).isEqualTo(expectedReads);
    }

    @Test
    void answersWithWhatTheListSaysForTheDate() throws IOException {
        StripArchive<String> archive = archive(Duration.ofMinutes(60));
        when(clock.instant()).thenReturn(NOW);

        assertThat(archive.find(OLDER)).contains("older");
        assertThat(archive.find(OLDER.plusDays(1))).isEmpty();
    }

    @Test
    void readsTheListAgainOnceForgotten() throws IOException {
        StripArchive<String> archive = archive(Duration.ofMinutes(60));
        when(clock.instant()).thenReturn(NOW);
        archive.find(OLDER);

        archive.forget("a strip it lists is gone");
        archive.find(OLDER);

        assertThat(reads).isEqualTo(2);
    }

    @Test
    void refusesAnEmptyListAndDoesNotRememberIt() {
        StripArchive<String> archive = new StripArchive<>("test", Duration.ofMinutes(60), clock, () -> {
            reads++;
            return new TreeMap<>();
        });

        assertThatThrownBy(() -> archive.find(OLDER)).isInstanceOf(IOException.class).hasMessageContaining("lists no strips");
        assertThatThrownBy(() -> archive.find(OLDER)).isInstanceOf(IOException.class);
        assertThat(reads).isEqualTo(2);
    }

    private StripArchive<String> archive(Duration maxAge) {
        return new StripArchive<>("test", maxAge, clock, () -> {
            reads++;
            NavigableMap<LocalDate, String> list = new TreeMap<>();
            list.put(OLDER, "older");
            list.put(NEWEST, "newest");
            return list;
        });
    }
}
