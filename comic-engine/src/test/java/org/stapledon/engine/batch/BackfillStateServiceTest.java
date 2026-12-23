package org.stapledon.engine.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.Gson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.batch.BackfillTask.StripBackfillTask;
import org.stapledon.engine.management.ComicIdFreedEvent;

@DisplayName("BackfillStateService")
class BackfillStateServiceTest {

    private static final ZoneId ZONE = ZoneId.of("America/Toronto");
    private static final LocalDate TODAY = LocalDate.of(2026, 9, 25);

    @TempDir
    Path tempDir;

    private CacheProperties cacheProperties;
    private Gson gson;
    private BackfillConfigurationService config;
    private Clock clock;
    private BackfillStateService service;

    @BeforeEach
    void setUp() {
        cacheProperties = CacheProperties.builder().location(tempDir.toString()).build();
        gson = GsonUtils.createGsonBuilder().create();
        // Zero values fall back to the built-in defaults: give up after 2, horizon after 3, 3 comics within 2 days, 7 recent days, retry after 30 days
        config = BackfillConfigurationService.builder().build();
        clock = clockAt(TODAY);
        service = new BackfillStateService(cacheProperties, gson, config, clock);
    }

    @Test
    @DisplayName("gives up on a date after repeated unavailable results")
    void givesUpAfterRepeatedFailures() {
        Comic comic = comic(1, "BC");
        LocalDate date = LocalDate.of(2025, 6, 29);

        service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        assertThat(service.isGivenUp(comic, date)).isFalse();

        service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        assertThat(service.isGivenUp(comic, date)).isTrue();
    }

    @Test
    @DisplayName("tries a given-up date again once the retry period has passed")
    void givenUpDatesExpire() {
        Comic comic = comic(1, "Agnes");
        LocalDate date = LocalDate.of(2026, 7, 5);
        service.recordUnavailable(comic, date, BackfillOutcome.DUPLICATE);
        service.recordUnavailable(comic, date, BackfillOutcome.DUPLICATE);
        service.flush();

        BackfillStateService later = new BackfillStateService(cacheProperties, gson, config, clockAt(TODAY.plusDays(31)));

        assertThat(later.isGivenUp(comic, date)).isFalse();
    }

    @Test
    @DisplayName("forgets a comic that is gone, also after a restart, and no other")
    void forgetsAComicThatIsGone() {
        LocalDate date = LocalDate.of(2025, 6, 29);
        for (Comic comic : List.of(comic(1, "Gone"), comic(2, "Kept"))) {
            service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
            service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        }
        service.flush();

        service.forgetComic(new ComicIdFreedEvent(1));

        BackfillStateService restarted = new BackfillStateService(cacheProperties, gson, config, clock);
        assertThat(restarted.isGivenUp(comic(1, "New"), date)).isFalse();
        assertThat(restarted.isGivenUp(comic(2, "Kept"), date)).isTrue();
    }

    @Test
    @DisplayName("a success clears the date's failures")
    void successClearsFailures() {
        Comic comic = comic(1, "BC");
        LocalDate date = TODAY.minusDays(1);
        service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);

        service.recordSuccess(comic, date);

        assertThat(service.isGivenUp(comic, date)).isFalse();
    }

    @Test
    @DisplayName("gives up on a numbered strip after repeated failures, remembering it on disk")
    void givesUpOnAStrip() {
        Comic comic = comic(1, "Freefall");

        service.recordStripFailure(comic, 7, BackfillOutcome.UNAVAILABLE);
        assertThat(service.isStripGivenUp(comic, 7)).isFalse();

        service.recordStripFailure(comic, 7, BackfillOutcome.DUPLICATE);
        service.flush();

        assertThat(new BackfillStateService(cacheProperties, gson, config, clock).isStripGivenUp(comic, 7)).isTrue();
        assertThat(service.isStripGivenUp(comic, 8)).isFalse();
    }

    @Test
    @DisplayName("counts a strip's errors once a day")
    void stripErrorsCountOnceADay() {
        Comic comic = comic(1, "Freefall");
        service.recordStripFailure(comic, 7, BackfillOutcome.ERROR);
        service.recordStripFailure(comic, 7, BackfillOutcome.ERROR);
        service.flush();
        assertThat(service.isStripGivenUp(comic, 7)).isFalse();

        BackfillStateService tomorrow = new BackfillStateService(cacheProperties, gson, config, clockAt(TODAY.plusDays(1)));
        tomorrow.recordStripFailure(comic, 7, BackfillOutcome.ERROR);

        assertThat(tomorrow.isStripGivenUp(comic, 7)).isTrue();
    }

    @Test
    @DisplayName("tries a given-up strip again after a success or once the retry period has passed")
    void givenUpStripsAreForgotten() {
        Comic comic = comic(1, "Freefall");
        for (int stripNumber : new int[] {7, 8}) {
            service.recordStripFailure(comic, stripNumber, BackfillOutcome.UNAVAILABLE);
            service.recordStripFailure(comic, stripNumber, BackfillOutcome.UNAVAILABLE);
        }
        service.recordStripSuccess(comic, 7);
        service.flush();

        assertThat(service.isStripGivenUp(comic, 7)).isFalse();
        assertThat(service.isStripGivenUp(comic, 8)).isTrue();
        assertThat(new BackfillStateService(cacheProperties, gson, config, clockAt(TODAY.plusDays(31))).isStripGivenUp(comic, 8)).isFalse();
    }

    @Test
    @DisplayName("learns a comic horizon after several old dates in a row are unavailable")
    void learnsComicHorizon() {
        Comic comic = comic(1, "Luann");
        LocalDate newest = TODAY.minusDays(8);

        service.recordUnavailable(comic, newest, BackfillOutcome.UNAVAILABLE);
        service.recordUnavailable(comic, newest.minusDays(1), BackfillOutcome.UNAVAILABLE);
        assertThat(service.horizonFloor(comic)).isEmpty();

        service.recordUnavailable(comic, newest.minusDays(2), BackfillOutcome.UNAVAILABLE);

        assertThat(service.horizonFloor(comic)).contains(newest);
    }

    @Test
    @DisplayName("recent-window failures don't count towards a horizon")
    void recentFailuresDoNotSetHorizon() {
        Comic comic = comic(1, "Luann");

        for (int i = 0; i < 5; i++) {
            service.recordUnavailable(comic, TODAY.minusDays(i), BackfillOutcome.UNAVAILABLE);
        }

        assertThat(service.horizonFloor(comic)).isEmpty();
    }

    @Test
    @DisplayName("the same date failing on several runs isn't mistaken for a horizon")
    void repeatedDateDoesNotSetHorizon() {
        Comic comic = comic(1, "BC");
        LocalDate date = LocalDate.of(2025, 6, 29);

        for (int i = 0; i < 5; i++) {
            service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        }

        assertThat(service.horizonFloor(comic)).isEmpty();
    }

    @Test
    @DisplayName("an older success breaks the run of failures")
    void successBreaksFailureRun() {
        Comic comic = comic(1, "Luann");
        LocalDate start = TODAY.minusDays(20);

        service.recordUnavailable(comic, start, BackfillOutcome.UNAVAILABLE);
        service.recordUnavailable(comic, start.minusDays(1), BackfillOutcome.UNAVAILABLE);
        service.recordSuccess(comic, start.minusDays(2));
        service.recordUnavailable(comic, start.minusDays(3), BackfillOutcome.UNAVAILABLE);

        assertThat(service.horizonFloor(comic)).isEmpty();
    }

    @Test
    @DisplayName("learns a source horizon when several comics stop at about the same age")
    void learnsSourceHorizon() {
        // Three comics hit a wall at 8, 9 and 8 days back; a fourth comic with no failures inherits the source horizon
        hitWall(comic(1, "Luann"), 8);
        hitWall(comic(2, "Ziggy"), 9);
        assertThat(service.horizonFloor(comic(4, "Pickles"))).isEmpty();

        hitWall(comic(3, "Shoe"), 8);

        assertThat(service.horizonFloor(comic(4, "Pickles"))).contains(TODAY.minusDays(9));
    }

    @Test
    @DisplayName("a download older than the source horizon clears it")
    void oldSuccessClearsSourceHorizon() {
        hitWall(comic(1, "Luann"), 8);
        hitWall(comic(2, "Ziggy"), 8);
        hitWall(comic(3, "Shoe"), 8);
        Comic other = comic(4, "Pickles");
        assertThat(service.horizonFloor(other)).isPresent();

        service.recordSuccess(other, TODAY.minusDays(40));

        assertThat(service.horizonFloor(other)).isEmpty();
    }

    @Test
    @DisplayName("counts today's attempts per source and starts over the next day")
    void countsAttemptsPerDay() {
        service.recordAttempt("gocomics");
        service.recordAttempt("gocomics");

        assertThat(service.attemptsToday("gocomics")).isEqualTo(2);
        assertThat(service.attemptsToday("comicskingdom")).isZero();

        BackfillStateService tomorrow = new BackfillStateService(cacheProperties, gson, config, clockAt(TODAY.plusDays(1)));
        assertThat(tomorrow.attemptsToday("gocomics")).isZero();
    }

    @Test
    @DisplayName("keeps changes in memory until flushed, then persists to backfill-state.json and reloads")
    void persistsAndReloads() {
        Comic comic = comic(1, "BC");
        LocalDate date = LocalDate.of(2025, 6, 29);
        service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        assertThat(Files.exists(tempDir.resolve(BackfillStateService.STATE_FILENAME))).isFalse();

        service.flush();

        assertThat(Files.exists(tempDir.resolve(BackfillStateService.STATE_FILENAME))).isTrue();
        BackfillStateService reloaded = new BackfillStateService(cacheProperties, gson, config, clock);
        assertThat(reloaded.isGivenUp(comic, date)).isTrue();
    }

    @Test
    @DisplayName("flush does nothing when nothing changed")
    void flushWithoutChangesDoesNotWrite() {
        service.isGivenUp(comic(1, "BC"), TODAY);

        service.flush();

        assertThat(Files.exists(tempDir.resolve(BackfillStateService.STATE_FILENAME))).isFalse();
    }

    @Test
    @DisplayName("flush drops expired failures and horizons from the file")
    void flushDropsExpiredEntries() throws Exception {
        Comic comic = comic(1, "Agnes");
        service.recordUnavailable(comic, LocalDate.of(2026, 7, 5), BackfillOutcome.UNAVAILABLE);
        hitWall(comic(2, "Luann"), 8);
        service.flush();
        assertThat(Files.readString(tempDir.resolve(BackfillStateService.STATE_FILENAME))).contains("2026-07-05", "Luann");

        BackfillStateService later = new BackfillStateService(cacheProperties, gson, config, clockAt(TODAY.plusDays(31)));
        later.recordAttempt("gocomics");
        later.flush();

        assertThat(Files.readString(tempDir.resolve(BackfillStateService.STATE_FILENAME))).doesNotContain("2026-07-05", "Luann");
    }

    @Test
    @DisplayName("reset forgets everything")
    void resetForgetsEverything() {
        Comic comic = comic(1, "BC");
        LocalDate date = LocalDate.of(2025, 6, 29);
        service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        hitWall(comic(2, "Luann"), 8);

        service.reset(null, null);

        assertThat(service.isGivenUp(comic, date)).isFalse();
        assertThat(service.horizonFloor(comic(2, "Luann"))).isEmpty();
        assertThat(new BackfillStateService(cacheProperties, gson, config, clock).isGivenUp(comic, date)).isFalse();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {"-, 1, false, true, true", "gocomics, -, false, false, true", "XKCD, -, true, true, false", "ALL, -, false, false, false"})
    @DisplayName("reset with a comic or a source forgets only theirs")
    void resetForgetsOnlyItsScope(String source, Integer comicId, boolean firstKept, boolean secondKept, boolean otherSourceKept) {
        LocalDate date = LocalDate.of(2025, 6, 29);
        Comic first = comic(1, "BC");
        Comic second = comic(2, "Luann");
        Comic otherSource = comic(3, "xkcd");
        otherSource.setSource("xkcd");
        for (Comic comic : List.of(first, second, otherSource)) {
            service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
            service.recordUnavailable(comic, date, BackfillOutcome.UNAVAILABLE);
        }

        service.reset(source, comicId);

        assertThat(List.of(service.isGivenUp(first, date), service.isGivenUp(second, date), service.isGivenUp(otherSource, date)))
                .containsExactly(firstKept, secondKept, otherSourceKept);
    }

    static Stream<BackfillTask> archiveTasks() {
        return Stream.of(new DateBackfillTask(comic(1, "Kevin and Kell"), LocalDate.of(1995, 9, 4)), new StripBackfillTask(comic(1, "xkcd"), 404));
    }

    @ParameterizedTest
    @MethodSource("archiveTasks")
    @DisplayName("a strip given up in a full archive stays given up, also after a restart")
    void archiveFailuresNeverExpire(BackfillTask task) {
        service.recordArchiveFailure(task, BackfillOutcome.UNAVAILABLE);
        assertThat(service.isArchiveGivenUp(task)).isFalse();
        service.recordArchiveFailure(task, BackfillOutcome.UNAVAILABLE);
        service.flush();

        BackfillStateService later = new BackfillStateService(cacheProperties, gson, config, clockAt(TODAY.plusYears(1)));
        later.recordAttempt("gocomics");
        later.flush();

        assertThat(later.isArchiveGivenUp(task)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = BackfillOutcome.class, names = {"ERROR", "NOT_SAVED"})
    @DisplayName("an outage while fetching an archive counts once a day")
    void archiveErrorsCountOnceADay(BackfillOutcome outcome) {
        BackfillTask task = new DateBackfillTask(comic(1, "Kevin and Kell"), LocalDate.of(1995, 9, 4));
        for (int i = 0; i < 3; i++) {
            service.recordArchiveFailure(task, outcome);
        }
        service.flush();
        assertThat(service.isArchiveGivenUp(task)).isFalse();

        BackfillStateService tomorrow = new BackfillStateService(cacheProperties, gson, config, clockAt(TODAY.plusDays(1)));
        tomorrow.recordArchiveFailure(task, outcome);

        assertThat(tomorrow.isArchiveGivenUp(task)).isTrue();
    }

    @Test
    @DisplayName("a date given up by the daily backfill is still tried for the archive")
    void otherFailuresDoNotCountForTheArchive() {
        Comic comic = comic(1, "Ctrl+Alt+Del");
        LocalDate date = TODAY.minusDays(3);
        service.recordFailure(comic, date, BackfillOutcome.UNAVAILABLE);
        service.recordFailure(comic, date, BackfillOutcome.UNAVAILABLE);
        BackfillTask task = new DateBackfillTask(comic, date);
        assertThat(service.isGivenUp(comic, date)).isTrue();
        assertThat(service.isArchiveGivenUp(task)).isFalse();

        service.recordArchiveFailure(task, BackfillOutcome.UNAVAILABLE);

        assertThat(service.isArchiveGivenUp(task)).isFalse();
    }

    @Test
    @DisplayName("remembers a complete archive, and when it was first complete, until the comic's source changes")
    void remembersACompleteArchive() {
        Comic comic = comic(1, "xkcd");
        service.recordArchiveComplete(comic, "1", "3340");
        service.flush();

        BackfillStateService later = new BackfillStateService(cacheProperties, gson, config, clockAt(TODAY.plusDays(40)));
        later.recordArchiveComplete(comic, "1", "3360");
        later.flush();

        assertThat(later.completedArchive(comic)).hasValueSatisfying(archive -> {
            assertThat(archive.getThrough()).isEqualTo("3360");
            assertThat(archive.getCompletedAt().toInstant()).isEqualTo(clock.instant());
        });
        comic.setSource("comicskingdom");
        assertThat(later.completedArchive(comic)).isEmpty();
        later.recordFailure(comic, TODAY, BackfillOutcome.UNAVAILABLE);
        assertThat(later.completedArchive(comic)).isEmpty();
    }

    @Test
    @DisplayName("a source stopped for the day may be asked again tomorrow")
    void stopsASourceForTheDay() {
        service.stopForToday("gocomics");
        service.flush();

        assertThat(service.isStoppedToday("gocomics")).isTrue();
        assertThat(service.isStoppedToday("comicskingdom")).isFalse();
        assertThat(new BackfillStateService(cacheProperties, gson, config, clockAt(TODAY.plusDays(1))).isStoppedToday("gocomics")).isFalse();
    }

    @Test
    @DisplayName("a corrupt state file starts empty instead of failing")
    void corruptFileStartsEmpty() throws Exception {
        Files.writeString(tempDir.resolve(BackfillStateService.STATE_FILENAME), "{not json");

        assertThat(service.isGivenUp(comic(1, "BC"), TODAY)).isFalse();
    }

    @Test
    @DisplayName("an unreadable state file is kept, and its content replaces what was learned meanwhile")
    void unreadableFileIsKept() throws Exception {
        Comic comic = comic(1, "BC");
        LocalDate givenUp = LocalDate.of(2025, 6, 29);
        service.recordUnavailable(comic, givenUp, BackfillOutcome.UNAVAILABLE);
        service.recordUnavailable(comic, givenUp, BackfillOutcome.UNAVAILABLE);
        service.flush();
        Path file = tempDir.resolve(BackfillStateService.STATE_FILENAME);
        String before = Files.readString(file);
        BackfillStateService restarted = new BackfillStateService(cacheProperties, gson, config, clock);

        setReadable(file, false);
        restarted.recordAttempt("gocomics");
        restarted.flush();
        restarted.reset(null, null);
        assertThat(restarted.attemptsToday("gocomics")).isEqualTo(1);

        setReadable(file, true);
        assertThat(Files.readString(file)).isEqualTo(before);
        assertThat(restarted.isGivenUp(comic, givenUp)).isTrue();
        assertThat(restarted.attemptsToday("gocomics")).isZero();
        restarted.recordAttempt("gocomics");
        restarted.flush();
        BackfillStateService reloaded = new BackfillStateService(cacheProperties, gson, config, clock);
        assertThat(reloaded.isGivenUp(comic, givenUp)).isTrue();
        assertThat(reloaded.attemptsToday("gocomics")).isEqualTo(1);
    }

    private static void setReadable(Path file, boolean readable) throws IOException {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(readable ? "rw-------" : "---------"));
    }

    private void hitWall(Comic comic, int daysBack) {
        LocalDate newest = TODAY.minusDays(daysBack);
        for (int i = 0; i < 3; i++) {
            service.recordUnavailable(comic, newest.minusDays(i), BackfillOutcome.UNAVAILABLE);
        }
    }

    private static Clock clockAt(LocalDate date) {
        Instant noon = date.atTime(12, 0).atZone(ZONE).toInstant();
        return Clock.fixed(noon, ZONE);
    }

    private static Comic comic(int id, String name) {
        Comic comic = new Comic();
        comic.setId(id);
        comic.setName(name);
        comic.setSource("gocomics");
        return comic;
    }
}
