package org.stapledon.engine.downloader;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.NavigableMap;
import java.util.Optional;

/**
 * A source's own list of its strips by date, for a source whose strip pages can't be addressed by date. Reading the whole list for every strip would cost
 * the site far more than the strips do, so it is kept for {@code downloader.sources.<source>.remember-archive-minutes}; unset or 0 reads it every time.
 * It only says where a strip is, and no image is kept. A date newer than the newest listed is always read again, as it may have been published since.
 */
@Slf4j
final class StripArchive<T> {

    /**
     * Reads the list from the source.
     */
    @FunctionalInterface
    interface Reader<T> {
        NavigableMap<LocalDate, T> read() throws IOException;
    }

    private final String name;
    private final Duration maxAge;
    private final Clock clock;
    private final Reader<T> reader;

    private NavigableMap<LocalDate, T> entries;
    private Instant readAt;

    /**
     * {@code name} says whose list this is, for the log.
     */
    StripArchive(String name, Duration maxAge, Clock clock, Reader<T> reader) {
        this.name = name;
        this.maxAge = maxAge;
        this.clock = clock;
        this.reader = reader;
    }

    /**
     * What the list says about {@code date}, reading the list first when the remembered one is too old to answer.
     *
     * @throws IOException if the list can't be read, or lists nothing (the page's layout has likely changed)
     */
    synchronized Optional<T> find(LocalDate date) throws IOException {
        return Optional.ofNullable(entries(date).get(date));
    }

    /**
     * The whole list, reading it first when the remembered one is too old or ends before {@code date}.
     *
     * @throws IOException as {@link #find}
     */
    synchronized NavigableMap<LocalDate, T> entries(LocalDate date) throws IOException {
        if (isUsableFor(date)) {
            log.info("Using the {} archive read {} minute(s) ago ({} dates) for {}", name, Duration.between(readAt, clock.instant()).toMinutes(), entries.size(),
                    date);
        } else {
            NavigableMap<LocalDate, T> read = reader.read();
            if (read.isEmpty()) {
                throw new IOException("The " + name + " archive lists no strips");
            }
            entries = read;
            readAt = clock.instant();
            log.info("Read the {} archive for {}: {} dates from {} to {}", name, date, read.size(), read.firstKey(), read.lastKey());
        }
        return entries;
    }

    /**
     * Drops the remembered list because the source no longer agrees with it, so the next lookup reads it again.
     */
    synchronized void forget(String mismatch) {
        if (entries != null && !maxAge.isZero()) {
            log.warn("Forgetting the remembered {} archive: {}", name, mismatch);
        }
        entries = null;
    }

    private boolean isUsableFor(LocalDate date) {
        return entries != null
                && clock.instant().isBefore(readAt.plus(maxAge))
                && !date.isAfter(entries.lastKey());
    }
}
