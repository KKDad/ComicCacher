package org.stapledon.engine.batch;

import com.google.gson.Gson;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.util.JsonStateFile;
import org.stapledon.common.util.NfsFileOperations;
import org.stapledon.engine.batch.BackfillState.ArchiveState;
import org.stapledon.engine.batch.BackfillState.ComicState;
import org.stapledon.engine.batch.BackfillState.Failure;
import org.stapledon.engine.batch.BackfillState.SourceState;
import org.stapledon.engine.batch.BackfillTask.DateBackfillTask;
import org.stapledon.engine.batch.BackfillTask.StripBackfillTask;
import org.stapledon.engine.management.ComicIdFreedEvent;

/**
 * Remembers what the comic backfill learned between runs, so it stops wasting requests:
 * <ul>
 * <li><b>Given-up dates:</b> a date that comes back unavailable, or as a duplicate of another date's image, {@code give-up-after} times is skipped.</li>
 * <li><b>Given-up strips:</b> the same for a numbered comic's strip, so one that can't be saved doesn't stop the walk back through its numbers. Other errors
 * count too, but once a day.</li>
 * <li><b>Comic horizon:</b> {@code horizon-consecutive-failures} different dates in a row coming back unavailable, all older than the recent window mean the source no longer
 * serves that comic's older strips (typically a subscription wall). Dates on or before the newest of those are skipped.</li>
 * <li><b>Source horizon:</b> when {@code horizon-min-comics} comics on one source reach a horizon at about the same age, that age becomes the source's horizon, so
 * every comic on the source stops there.</li>
 * </ul>
 * What fails while a comic's full archive is fetched is given up for good, until {@link #reset} or a success. So is a complete archive remembered.
 * <p>
 * Other given-up dates and strips, and horizons, expire after {@code retry-given-up-after-days}, so a site that relaxes its paywall is noticed. A successful download older than a
 * horizon clears it.
 * <p>
 * State is kept in memory and written to {@code backfill-state.json} in the cache root by {@link #flush()} (the backfill job calls it after each chunk), atomically
 * and with expired entries dropped. While the file can't be read, what the backfill learns stays in memory; once it can, the file's content replaces
 * it, and anything lost is learned again.
 */
@Slf4j
@Service
public class BackfillStateService {

    static final String STATE_FILENAME = "backfill-state.json";

    private final Gson gson;
    private final BackfillConfigurationService config;
    private final Clock clock;
    private final JsonStateFile<BackfillState> stateFile;

    private BackfillState state;
    private boolean dirty;

    @Autowired
    public BackfillStateService(CacheProperties cacheProperties, @Qualifier("gsonWithLocalDate") Gson gson, BackfillConfigurationService config, Clock clock) {
        this.gson = gson;
        this.config = config;
        this.clock = clock;
        this.stateFile = new JsonStateFile<>(NfsFileOperations.resolvePath(cacheProperties.getLocation(), STATE_FILENAME), this::parse);
    }

    /**
     * True when this comic's date has failed often enough recently that backfill should leave it alone.
     */
    public synchronized boolean isGivenUp(Comic comic, LocalDate date) {
        return Optional.ofNullable(load().getComics().get(key(comic)))
                .map(c -> c.getFailures().get(date.toString()))
                .filter(this::isFinal)
                .isPresent();
    }

    /**
     * True when this numbered strip has failed often enough recently that backfill should pass over it.
     */
    public synchronized boolean isStripGivenUp(Comic comic, int stripNumber) {
        return Optional.ofNullable(load().getComics().get(key(comic)))
                .map(c -> c.getStripFailures().get(String.valueOf(stripNumber)))
                .filter(this::isFinal)
                .isPresent();
    }

    /**
     * True when fetching this comic's full archive should pass over the strip: it has failed often enough while doing so. Failures from other backfills
     * don't count, since those only skip a strip for a while.
     */
    public synchronized boolean isArchiveGivenUp(BackfillTask task) {
        return Optional.ofNullable(load().getComics().get(key(task.comic())))
                .map(c -> failures(c, task).get(position(task)))
                .filter(this::isGivenUpForGood)
                .isPresent();
    }

    /**
     * The part of this comic's full archive that is complete, if it has been completed at its current source.
     */
    public synchronized Optional<ArchiveState> completedArchive(Comic comic) {
        return Optional.ofNullable(load().getComics().get(key(comic)))
                .filter(c -> Objects.equals(comic.getSource(), c.getSource()))
                .map(ComicState::getArchive);
    }

    /**
     * How many strips were given up while this comic's full archive was fetched.
     */
    public synchronized int archiveGivenUpCount(Comic comic) {
        return Optional.ofNullable(load().getComics().get(key(comic)))
                .map(c -> Math.toIntExact(Stream.of(c.getFailures(), c.getStripFailures())
                        .flatMap(failures -> failures.values().stream())
                        .filter(this::isGivenUpForGood)
                        .count()))
                .orElse(0);
    }

    /**
     * Forgets the strips given up while this comic's full archive was fetched, so they are asked for again. Returns how many there were.
     */
    public synchronized int retryArchiveGivenUp(Comic comic) {
        int strips = archiveGivenUpCount(comic);
        if (strips > 0) {
            ComicState c = comicState(comic);
            c.getFailures().values().removeIf(this::isGivenUpForGood);
            c.getStripFailures().values().removeIf(this::isGivenUpForGood);
            c.setArchive(null);
            save();
        }
        return strips;
    }

    /**
     * True when the source refused so much today that it should be asked for nothing more.
     */
    public synchronized boolean isStoppedToday(String source) {
        return Optional.ofNullable(load().getSources().get(source)).filter(src -> today().equals(src.getStoppedOn())).isPresent();
    }

    /**
     * Asks a source for nothing more until tomorrow.
     */
    public synchronized void stopForToday(String source) {
        load().getSources().computeIfAbsent(source, _ -> new SourceState()).setStoppedOn(today());
        dirty = true;
        log.warn("Backfill leaves source {} alone for the rest of today", source);
    }

    /**
     * The newest date backfill must not scan at or before for this comic, from the comic's or the source's learned horizon, whichever is newer.
     */
    public synchronized Optional<LocalDate> horizonFloor(Comic comic) {
        BackfillState s = load();
        Optional<LocalDate> comicFloor = Optional.ofNullable(s.getComics().get(key(comic)))
                .filter(c -> c.getHorizonDate() != null && !isExpired(c.getHorizonDetectedAt()))
                .map(ComicState::getHorizonDate);
        Optional<LocalDate> sourceFloor = Optional.ofNullable(comic.getSource())
                .map(src -> s.getSources().get(src))
                .filter(src -> src.getHorizonDays() != null && !isExpired(src.getHorizonDetectedAt()))
                .map(src -> today().minusDays(src.getHorizonDays()));
        if (comicFloor.isPresent() && sourceFloor.isPresent()) {
            return Optional.of(comicFloor.get().isAfter(sourceFloor.get()) ? comicFloor.get() : sourceFloor.get());
        }
        return comicFloor.or(() -> sourceFloor);
    }

    /**
     * Backfill downloads already attempted today against {@code source}.
     */
    public synchronized int attemptsToday(String source) {
        return Optional.ofNullable(load().getSources().get(source))
                .filter(src -> today().equals(src.getAttemptDate()))
                .map(SourceState::getAttemptsOnDate)
                .orElse(0);
    }

    /**
     * Counts one backfill download attempt against {@code source}.
     */
    public synchronized void recordAttempt(String source) {
        SourceState src = load().getSources().computeIfAbsent(source, k -> new SourceState());
        if (!today().equals(src.getAttemptDate())) {
            src.setAttemptDate(today());
            src.setAttemptsOnDate(0);
        }
        src.setAttemptsOnDate(src.getAttemptsOnDate() + 1);
        dirty = true;
    }

    /**
     * Records a date the source didn't have, or served as another date's image.
     */
    public synchronized void recordFailure(Comic comic, LocalDate date, BackfillOutcome outcome) {
        countFailure(new DateBackfillTask(comic, date), outcome);
    }

    /**
     * Records a failed date as {@link #recordFailure} does, and learns a horizon when enough of them line up.
     */
    public synchronized void recordUnavailable(Comic comic, LocalDate date, BackfillOutcome outcome) {
        Failure failure = countFailure(new DateBackfillTask(comic, date), outcome);

        // Count each date once towards a horizon, so one date failing on several runs isn't mistaken for a wall
        if (failure.getCount() == 1 && isOlderThanRecentWindow(comic, date)) {
            ComicState c = comicState(comic);
            if (c.getConsecutiveOldFailures() == 0 || c.getConsecutiveOldFailuresNewest() == null || date.isAfter(c.getConsecutiveOldFailuresNewest())) {
                c.setConsecutiveOldFailuresNewest(date);
            }
            c.setConsecutiveOldFailures(c.getConsecutiveOldFailures() + 1);
            if (c.getConsecutiveOldFailures() >= config.getHorizonConsecutiveFailures()) {
                setComicHorizon(comic, c, c.getConsecutiveOldFailuresNewest());
            }
        }
    }

    /**
     * Records a numbered strip that couldn't be saved. An error may pass, so only the first of a day counts.
     */
    public synchronized void recordStripFailure(Comic comic, int stripNumber, BackfillOutcome outcome) {
        countFailure(new StripBackfillTask(comic, stripNumber), outcome);
    }

    /**
     * Records a strip that couldn't be saved while its comic's full archive was fetched. It never expires. Failures from other backfills don't count
     * towards giving it up.
     */
    public synchronized void recordArchiveFailure(BackfillTask task, BackfillOutcome outcome) {
        Map<String, Failure> failures = failures(comicState(task.comic()), task);
        if (!failures.computeIfAbsent(position(task), _ -> new Failure()).isArchive()) {
            failures.put(position(task), Failure.builder().archive(true).build());
        }
        countFailure(task, outcome);
    }

    /**
     * Records that every strip of a comic's full archive, from {@code start} to {@code through}, is stored or given up.
     */
    public synchronized void recordArchiveComplete(Comic comic, String start, String through) {
        ComicState c = comicState(comic);
        if (c.getArchive() == null) {
            log.info("The archive of {} is complete, from {} to {}", comic.getName(), start, through);
        }
        c.setArchive(new ArchiveState(Optional.ofNullable(c.getArchive()).map(ArchiveState::getCompletedAt).orElseGet(this::now), start, through));
        dirty = true;
    }

    /**
     * Forgets that a comic's full archive was complete, so all of it is looked at again.
     */
    public synchronized void reopenArchive(Comic comic) {
        comicState(comic).setArchive(null);
        dirty = true;
    }

    /**
     * Clears a numbered strip's failures once it is downloaded and saved.
     */
    public synchronized void recordStripSuccess(Comic comic, int stripNumber) {
        ComicState c = load().getComics().get(key(comic));
        if (c != null && c.getStripFailures().remove(String.valueOf(stripNumber)) != null) {
            dirty = true;
        }
    }

    /**
     * Records a strip that was downloaded and saved: clears that date's failures, breaks any run of old failures, and drops a horizon the download proves wrong.
     */
    public synchronized void recordSuccess(Comic comic, LocalDate date) {
        BackfillState s = load();
        ComicState c = s.getComics().get(key(comic));
        boolean changed = false;
        if (c != null) {
            changed = c.getFailures().remove(date.toString()) != null;
            if (isOlderThanRecentWindow(comic, date) && c.getConsecutiveOldFailures() > 0) {
                c.setConsecutiveOldFailures(0);
                c.setConsecutiveOldFailuresNewest(null);
                changed = true;
            }
            if (c.getHorizonDate() != null && !date.isAfter(c.getHorizonDate())) {
                log.info("Backfill clearing horizon {} for {}: {} downloaded", c.getHorizonDate(), comic.getName(), date);
                c.setHorizonDate(null);
                c.setHorizonDetectedAt(null);
                changed = true;
            }
        }
        SourceState src = comic.getSource() == null ? null : s.getSources().get(comic.getSource());
        if (src != null && src.getHorizonDays() != null && ChronoUnit.DAYS.between(date, today()) >= src.getHorizonDays()) {
            log.info("Backfill clearing {}-day horizon for source {}: {} {} downloaded", src.getHorizonDays(), comic.getSource(), comic.getName(), date);
            src.setHorizonDays(null);
            src.setHorizonDetectedAt(null);
            changed = true;
        }
        if (changed) {
            dirty = true;
        }
    }

    /**
     * Forgets what was learned about a comic that is gone.
     */
    @EventListener
    public synchronized void forgetComic(ComicIdFreedEvent event) {
        if (load().getComics().remove(String.valueOf(event.comicId())) != null) {
            dirty = true;
            flush();
        }
    }

    /**
     * Forgets what was learned: given-up dates and strips, horizons, complete archives, attempt counts and stops for the day. With a comic id only that
     * comic's, with a source only that source's and its comics', and otherwise everything. Does nothing while the state file can't be read: its content
     * would come back.
     */
    public synchronized void reset(String sourceFilter, Integer comicId) {
        BackfillState s = load();
        if (stateFile.isUnreadable()) {
            log.warn("Backfill state not reset: its file can't be read");
            return;
        }
        if (comicId != null) {
            s.getComics().remove(String.valueOf(comicId));
        } else if (BackfillCandidates.isEverySource(sourceFilter)) {
            state = new BackfillState();
        } else {
            s.getSources().keySet().removeIf(sourceFilter::equalsIgnoreCase);
            s.getComics().values().removeIf(c -> sourceFilter.equalsIgnoreCase(c.getSource()));
        }
        save();
        log.info("Backfill state reset (source={}, comic={})", sourceFilter, comicId);
    }

    /**
     * Writes the in-memory state to {@code backfill-state.json} if it changed since the last write, first dropping entries that have expired.
     */
    public synchronized void flush() {
        if (!dirty) {
            return;
        }
        pruneExpired();
        save();
    }

    private void pruneExpired() {
        BackfillState s = load();
        s.getComics().values().forEach(c -> {
            c.getStripFailures().values().removeIf(this::isExpired);
            c.getFailures().values().removeIf(this::isExpired);
            if (c.getFailures().isEmpty()) {
                // The dates behind any run of old failures have expired too
                c.setConsecutiveOldFailures(0);
                c.setConsecutiveOldFailuresNewest(null);
            }
            if (c.getHorizonDate() != null && isExpired(c.getHorizonDetectedAt())) {
                c.setHorizonDate(null);
                c.setHorizonDetectedAt(null);
            }
        });
        s.getComics().values().removeIf(c -> c.getFailures().isEmpty() && c.getStripFailures().isEmpty() && c.getHorizonDate() == null
                && c.getConsecutiveOldFailures() == 0 && c.getArchive() == null);
        s.getSources().values().forEach(src -> {
            if (src.getHorizonDays() != null && isExpired(src.getHorizonDetectedAt())) {
                src.setHorizonDays(null);
                src.setHorizonDetectedAt(null);
            }
        });
    }

    private void setComicHorizon(Comic comic, ComicState c, LocalDate horizon) {
        if (horizon.equals(c.getHorizonDate()) && !isExpired(c.getHorizonDetectedAt())) {
            return;
        }
        c.setHorizonDate(horizon);
        c.setHorizonDetectedAt(now());
        log.info("Backfill learned horizon for {}: nothing on or before {} ({} days back)", comic.getName(), horizon, ChronoUnit.DAYS.between(horizon, today()));
        learnSourceHorizon(comic.getSource(), horizon);
    }

    /**
     * Sets the source's horizon when enough of its comics have horizons of about the same age as {@code horizon}.
     */
    private void learnSourceHorizon(String source, LocalDate horizon) {
        if (source == null) {
            return;
        }
        long age = ChronoUnit.DAYS.between(horizon, today());
        List<Long> matchingAges = new ArrayList<>();
        for (ComicState other : load().getComics().values()) {
            if (source.equals(other.getSource()) && other.getHorizonDate() != null && !isExpired(other.getHorizonDetectedAt())) {
                long otherAge = ChronoUnit.DAYS.between(other.getHorizonDate(), today());
                if (Math.abs(otherAge - age) <= config.getHorizonToleranceDays()) {
                    matchingAges.add(otherAge);
                }
            }
        }
        if (matchingAges.size() < config.getHorizonMinComics()) {
            return;
        }
        int horizonDays = (int) matchingAges.stream().mapToLong(Long::longValue).max().orElse(age);
        SourceState src = load().getSources().computeIfAbsent(source, k -> new SourceState());
        if (src.getHorizonDays() == null || src.getHorizonDays() != horizonDays) {
            src.setHorizonDays(horizonDays);
            src.setHorizonDetectedAt(now());
            log.warn("Backfill learned horizon for source {}: {} comics stop at about {} days back; scanning no further than that",
                    source, matchingAges.size(), horizonDays);
        }
    }

    private boolean isOlderThanRecentWindow(Comic comic, LocalDate date) {
        return date.isBefore(today().minusDays(config.getRecentDaysForSource(comic.getSource()) - 1L));
    }

    /**
     * Counts a failure of a strip, starting over when the last one has expired. An error, or a strip that wasn't stored, may pass, so only the first of a
     * day counts.
     */
    private Failure countFailure(BackfillTask task, BackfillOutcome outcome) {
        Failure failure = failures(comicState(task.comic()), task).computeIfAbsent(position(task), _ -> new Failure());
        boolean mayPass = !outcome.isAnswer();
        if (mayPass && isFromToday(failure.getLastAttempt())) {
            return failure;
        }
        failure.setCount(isExpired(failure) ? 1 : failure.getCount() + 1);
        failure.setLastOutcome(outcome.name());
        failure.setLastAttempt(now());
        dirty = true;
        if (failure.getCount() == config.getGiveUpAfter()) {
            log.info("Backfill giving up on {} {} after {} failures, the last {}", task.comic().getName(), task.target(), failure.getCount(), outcome);
        }
        return failure;
    }

    private static Map<String, Failure> failures(ComicState comic, BackfillTask task) {
        return switch (task) {
            case DateBackfillTask _ -> comic.getFailures();
            case StripBackfillTask _ -> comic.getStripFailures();
        };
    }

    private static String position(BackfillTask task) {
        return switch (task) {
            case DateBackfillTask(var _, var date) -> date.toString();
            case StripBackfillTask(var _, var stripNumber) -> String.valueOf(stripNumber);
        };
    }

    private boolean isGivenUpForGood(Failure failure) {
        return failure.isArchive() && isFinal(failure);
    }

    private boolean isFinal(Failure failure) {
        return failure.getCount() >= config.getGiveUpAfter() && !isExpired(failure);
    }

    private boolean isFromToday(OffsetDateTime at) {
        return at != null && at.atZoneSameInstant(clock.getZone()).toLocalDate().equals(today());
    }

    private boolean isExpired(Failure failure) {
        return !failure.isArchive() && isExpired(failure.getLastAttempt());
    }

    private boolean isExpired(OffsetDateTime at) {
        return at != null && at.isBefore(now().minusDays(config.getRetryGivenUpAfterDays()));
    }

    private ComicState comicState(Comic comic) {
        // What was learned at a comic's old source says nothing about its new one
        ComicState c = load().getComics().compute(key(comic),
                (_, known) -> known == null || known.getSource() != null && !known.getSource().equals(comic.getSource()) ? new ComicState() : known);
        c.setName(comic.getName());
        c.setSource(comic.getSource());
        return c;
    }

    private static String key(Comic comic) {
        return String.valueOf(comic.getId());
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
    }

    private BackfillState load() {
        if (state != null && !stateFile.isUnreadable()) {
            return state;
        }
        try {
            state = stateFile.read().orElseGet(BackfillState::new);
        } catch (IOException _) {
            state = Optional.ofNullable(state).orElseGet(BackfillState::new);
        }
        return state;
    }

    private BackfillState parse(String json) {
        BackfillState loaded = gson.fromJson(json, BackfillState.class);
        if (loaded == null) {
            return null;
        }
        loaded.setSources(Optional.ofNullable(loaded.getSources()).orElseGet(HashMap::new));
        loaded.setComics(Optional.ofNullable(loaded.getComics()).orElseGet(HashMap::new));
        loaded.getComics().values().forEach(c -> {
            c.setFailures(Optional.ofNullable(c.getFailures()).orElseGet(HashMap::new));
            c.setStripFailures(Optional.ofNullable(c.getStripFailures()).orElseGet(HashMap::new));
        });
        return loaded;
    }

    private void save() {
        if (stateFile.isUnreadable()) {
            return;
        }
        try {
            stateFile.write(gson.toJson(state));
            dirty = false;
        } catch (IOException e) {
            log.error("Failed to write the backfill state; it stays dirty and is retried on the next flush", e);
        }
    }
}
