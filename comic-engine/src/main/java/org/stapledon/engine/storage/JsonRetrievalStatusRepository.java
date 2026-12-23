package org.stapledon.engine.storage;

import com.google.gson.Gson;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicRetrievalRecordStorage;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.dto.FirstFailure;
import org.stapledon.common.repository.RetrievalStatusRepository;
import org.stapledon.common.util.JsonStateFile;
import org.stapledon.common.util.NfsFileOperations;

/**
 * Keeps the retrieval records in memory and writes every change to {@code retrieval-status.json} in the cache root.
 * <p>
 * While the file can't be read, records are kept in memory only. Once it can, they are saved again on top of the file's records, in order, so
 * attempt counts come out as if the file had been there all along.
 */
@Slf4j
@ToString
@Repository
public class JsonRetrievalStatusRepository implements RetrievalStatusRepository {
    private static final String STORAGE_FILE = "retrieval-status.json";

    private final Gson gson;
    private final Clock clock;
    private final JsonStateFile<ComicRetrievalRecordStorage> storageFile;

    /** Records saved while the file couldn't be read. */
    private final List<ComicRetrievalRecord> unsaved = new ArrayList<>();

    private ComicRetrievalRecordStorage recordStorage;

    public JsonRetrievalStatusRepository(@Qualifier("gsonWithLocalDate") Gson gson, CacheProperties cacheProperties, Clock clock) {
        this.gson = gson;
        this.clock = clock;
        this.storageFile = new JsonStateFile<>(NfsFileOperations.resolvePath(cacheProperties.getLocation(), STORAGE_FILE), this::parse);
    }

    private ComicRetrievalRecordStorage parse(String json) {
        return Optional.ofNullable(gson.fromJson(json, ComicRetrievalRecordStorage.class))
                .filter(storage -> storage.getRecords() != null)
                .orElse(null);
    }

    /**
     * Reset the records (for testing purposes).
     */
    @Override
    public synchronized void resetRecords() {
        recordStorage = new ComicRetrievalRecordStorage();
        unsaved.clear();
    }

    /**
     * The records, read from the file on first use and again after a failed read. Callers hold the lock.
     */
    private ComicRetrievalRecordStorage loadRecords() {
        if (recordStorage != null && !storageFile.isUnreadable()) {
            return recordStorage;
        }
        try {
            recordStorage = storageFile.read().orElseGet(ComicRetrievalRecordStorage::new);
            if (!unsaved.isEmpty()) {
                unsaved.forEach(record -> merge(recordStorage, record));
                unsaved.clear();
                saveRecords();
            }
        } catch (IOException _) {
            recordStorage = Optional.ofNullable(recordStorage).orElseGet(ComicRetrievalRecordStorage::new);
        }
        return recordStorage;
    }

    /**
     * Writes the records to the file, unless it can't be read. Callers hold the lock.
     */
    private void saveRecords() {
        if (storageFile.isUnreadable()) {
            return;
        }
        recordStorage.setLastUpdated(OffsetDateTime.now(ZoneOffset.UTC));
        try {
            storageFile.write(gson.toJson(recordStorage));
        } catch (IOException e) {
            log.error("Failed to save retrieval records", e);
        }
    }

    /**
     * Saves the record, stamping {@code attemptedAt} when it has none, and replaces the record for the same comic and date, or strip number.
     * Matching by name and date as well as by id replaces records written before ids used the comic id. The saved record's {@code attempts} and
     * {@code firstFailure} carry on from the one it replaces.
     */
    @Override
    public synchronized void saveRecord(ComicRetrievalRecord record) {
        ComicRetrievalRecordStorage storage = loadRecords();

        ComicRetrievalRecord stamped = record.getAttemptedAt() != null ? record
                : record.toBuilder().attemptedAt(OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC)).build();
        merge(storage, stamped);
        if (storageFile.isUnreadable()) {
            unsaved.add(stamped);
        }
        saveRecords();
    }

    private static void merge(ComicRetrievalRecordStorage storage, ComicRetrievalRecord record) {
        Predicate<ComicRetrievalRecord> sameDay = r -> record.getComicDate() != null && record.getComicDate().equals(r.getComicDate())
                && Objects.equals(r.getComicName(), record.getComicName());
        Predicate<ComicRetrievalRecord> sameNumber = r -> record.getStripNumber() != null && record.getStripNumber().equals(r.getStripNumber())
                && Objects.equals(r.getComicId(), record.getComicId());
        Predicate<ComicRetrievalRecord> sameStrip = sameDay.or(sameNumber).or(r -> r.getId().equals(record.getId()));
        Optional<ComicRetrievalRecord> previous = storage.getRecords().stream()
                .filter(sameStrip)
                .findFirst();
        ComicRetrievalRecord merged = withHistory(record, previous);
        storage.getRecords().removeIf(sameStrip);
        storage.getRecords().add(merged);
    }

    private static ComicRetrievalRecord withHistory(ComicRetrievalRecord record, Optional<ComicRetrievalRecord> previous) {
        int attempts = previous.map(p -> {
            int earlier = Optional.ofNullable(p.getAttempts()).orElse(1);
            // StripDownloadService records a failed save over the SUCCESS the downloader has just recorded: one attempt, not two
            boolean sameAttempt = record.getStatus() == ComicRetrievalStatus.STORAGE_ERROR && p.getStatus() == ComicRetrievalStatus.SUCCESS;
            return sameAttempt ? earlier : earlier + 1;
        }).orElse(1);
        FirstFailure firstFailure = previous.map(ComicRetrievalRecord::getFirstFailure)
                .or(() -> previous.flatMap(JsonRetrievalStatusRepository::asFailure))
                .or(() -> asFailure(record))
                .orElse(null);
        return record.toBuilder()
                .attempts(attempts)
                .firstFailure(firstFailure)
                .build();
    }

    private static Optional<FirstFailure> asFailure(ComicRetrievalRecord record) {
        return Optional.of(record)
                .filter(r -> r.getStatus() != ComicRetrievalStatus.SUCCESS)
                .map(r -> new FirstFailure(r.getStatus(), r.getAttemptedAt()));
    }

    @Override
    public synchronized Optional<ComicRetrievalRecord> getRecord(String id) {
        ComicRetrievalRecordStorage storage = loadRecords();

        return storage.getRecords().stream()
                .filter(record -> record.getId().equals(id))
                .findFirst();
    }

    @Override
    public synchronized List<ComicRetrievalRecord> getRecords(
            String comicName,
            ComicRetrievalStatus status,
            LocalDate fromDate,
            LocalDate toDate,
            int limit) {

        ComicRetrievalRecordStorage storage = loadRecords();

        return storage.getRecords().stream()
                .filter(record -> comicName == null || record.getComicName().equals(comicName))
                .filter(record -> status == null || record.getStatus() == status)
                .filter(record -> fromDate == null
                        || (record.getComicDate() != null && !record.getComicDate().isBefore(fromDate)))
                .filter(record -> toDate == null
                        || (record.getComicDate() != null && !record.getComicDate().isAfter(toDate)))
                // Latest first, then the numbered strips without a date
                .sorted(Comparator.comparing(ComicRetrievalRecord::getComicDate, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(limit)
                .collect(Collectors.toList());
    }

    @Override
    public synchronized boolean deleteRecord(String id) {
        ComicRetrievalRecordStorage storage = loadRecords();

        int initialSize = storage.getRecords().size();
        storage.getRecords().removeIf(record -> record.getId().equals(id));
        unsaved.removeIf(record -> record.getId().equals(id));

        if (storage.getRecords().size() < initialSize) {
            saveRecords();
            return true;
        }

        return false;
    }

    @Override
    public synchronized int purgeOldRecords(int daysToKeep) {
        ComicRetrievalRecordStorage storage = loadRecords();

        int initialSize = storage.getRecords().size();
        OffsetDateTime cutoff = OffsetDateTime.now(clock).minusDays(daysToKeep);
        LocalDate cutoffDate = LocalDate.now(clock).minusDays(daysToKeep);

        // By when the attempt was made, so a backfill of an old strip keeps its record; older records have only the strip's date
        storage.getRecords().removeIf(record -> record.getAttemptedAt() != null
                ? record.getAttemptedAt().isBefore(cutoff)
                : record.getComicDate().isBefore(cutoffDate));

        int removedCount = initialSize - storage.getRecords().size();

        if (removedCount > 0) {
            saveRecords();
            log.info("Purged {} retrieval records older than {} days", removedCount, daysToKeep);
        }

        return removedCount;
    }
}
