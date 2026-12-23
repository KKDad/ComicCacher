package org.stapledon.engine.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.stapledon.common.dto.ComicRetrievalStatus.NETWORK_ERROR;
import static org.stapledon.common.dto.ComicRetrievalStatus.PARSING_ERROR;
import static org.stapledon.common.dto.ComicRetrievalStatus.RATE_LIMITED;
import static org.stapledon.common.dto.ComicRetrievalStatus.STORAGE_ERROR;
import static org.stapledon.common.dto.ComicRetrievalStatus.SUCCESS;

import com.google.gson.Gson;
import com.google.gson.JsonDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicRetrievalRecordStorage;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.dto.FirstFailure;
import org.stapledon.common.util.GsonUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

class JsonRetrievalStatusRepositoryTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-02T16:00:00Z"), ZoneId.of("America/Toronto"));

    @TempDir
    Path cacheRoot;

    @Test
    void purgeFallsBackToTheStripDateForRecordsWrittenWithoutAnAttemptTime() throws Exception {
        // Written before attemptedAt was kept: one strip from last month, one from yesterday
        Files.writeString(cacheRoot.resolve("retrieval-status.json"), """
                {"lastUpdated": "2026-10-01T12:00:00Z", "records": [
                  {"id": "Old_2026-08-20", "comicName": "Old", "comicDate": "2026-08-20", "status": "SUCCESS"},
                  {"id": "New_2026-10-01", "comicName": "New", "comicDate": "2026-10-01", "status": "SUCCESS"}
                ]}
                """);
        JsonRetrievalStatusRepository repository = new JsonRetrievalStatusRepository(GsonUtils.createGson(),
                CacheProperties.builder().location(cacheRoot.toString()).build(), CLOCK);

        assertThat(repository.purgeOldRecords(30)).isEqualTo(1);

        assertThat(repository.getRecords(null, null, null, null, 10)).extracting(ComicRetrievalRecord::getComicName).containsExactly("New");
    }

    @Test
    void saveStampsTheAttemptTimeFromTheClock() {
        JsonRetrievalStatusRepository repository = new JsonRetrievalStatusRepository(GsonUtils.createGson(),
                CacheProperties.builder().location(cacheRoot.toString()).build(), CLOCK);

        repository.saveRecord(ComicRetrievalRecord.success(7, "Garfield", CLOCK.instant().atZone(CLOCK.getZone()).toLocalDate(), "gocomics", 100, 2000L));

        assertThat(repository.getRecords(null, null, null, null, 1).getFirst().getAttemptedAt())
                .isEqualTo(OffsetDateTime.parse("2026-10-02T16:00:00Z"));
    }

    /**
     * {@code seeded} is a record written before attempts were kept (null for none); the saves are made in order, an hour apart.
     */
    record MergeCase(String label, String seeded, List<ComicRetrievalStatus> saves, int attempts, FirstFailure firstFailure) {
        @Override
        public String toString() {
            return label;
        }
    }

    static Stream<MergeCase> mergeCases() {
        return Stream.of(
                new MergeCase("first save succeeds", null, List.of(SUCCESS), 1, null),
                new MergeCase("first save fails", null, List.of(NETWORK_ERROR), 1, new FirstFailure(NETWORK_ERROR, at(0))),
                new MergeCase("failure then success", null, List.of(RATE_LIMITED, SUCCESS), 2, new FirstFailure(RATE_LIMITED, at(0))),
                new MergeCase("success then failure", null, List.of(SUCCESS, NETWORK_ERROR), 2, new FirstFailure(NETWORK_ERROR, at(1))),
                new MergeCase("two failures keep the first", null, List.of(RATE_LIMITED, NETWORK_ERROR, SUCCESS), 3,
                        new FirstFailure(RATE_LIMITED, at(0))),
                new MergeCase("old failed record", "\"status\": \"PARSING_ERROR\", \"attemptedAt\": \"2026-10-01T10:00:00Z\"", List.of(SUCCESS), 2,
                        new FirstFailure(PARSING_ERROR, OffsetDateTime.parse("2026-10-01T10:00:00Z"))),
                new MergeCase("old failed record without a time", "\"status\": \"PARSING_ERROR\"", List.of(SUCCESS), 2,
                        new FirstFailure(PARSING_ERROR, null)),
                new MergeCase("old success record", "\"status\": \"SUCCESS\"", List.of(SUCCESS), 2, null),
                new MergeCase("failed save over its success", null, List.of(SUCCESS, STORAGE_ERROR), 1, new FirstFailure(STORAGE_ERROR, at(1))),
                new MergeCase("failed save after a retry", null, List.of(RATE_LIMITED, SUCCESS, STORAGE_ERROR), 2,
                        new FirstFailure(RATE_LIMITED, at(0))),
                new MergeCase("storage error over a failure", null, List.of(NETWORK_ERROR, STORAGE_ERROR), 2,
                        new FirstFailure(NETWORK_ERROR, at(0))));
    }

    @ParameterizedTest
    @MethodSource("mergeCases")
    void saveCarriesTheAttemptHistoryForward(MergeCase merge) throws Exception {
        if (merge.seeded() != null) {
            writeRecord(merge.seeded());
        }
        JsonRetrievalStatusRepository repository = repository();

        for (int i = 0; i < merge.saves().size(); i++) {
            repository.saveRecord(attempt(merge.saves().get(i)).toBuilder().attemptedAt(at(i)).build());
        }

        assertThat(repository.getRecords(null, null, null, null, 10)).singleElement().satisfies(saved -> {
            assertThat(saved.getAttempts()).isEqualTo(merge.attempts());
            assertThat(saved.getFirstFailure()).isEqualTo(merge.firstFailure());
        });
    }

    @Test
    void failedNumberedStripsAreKeptApartFromEachOtherAndFromTheDay() {
        LocalDate today = LocalDate.now(CLOCK);
        JsonRetrievalStatusRepository repository = repository();
        repository.saveRecord(ComicRetrievalRecord.success(7, "Freefall", today, "freefall", 100, 2000L).toBuilder().stripNumber(4469).build());
        repository.saveRecord(failedStrip(2840));
        repository.saveRecord(failedStrip(3018));
        repository.saveRecord(failedStrip(3018));

        // As they are read back from the file; the ones without a date come last
        List<ComicRetrievalRecord> records = repository().getRecords("Freefall", null, null, null, 10);
        assertThat(records).extracting(ComicRetrievalRecord::getStripNumber).containsExactly(4469, 2840, 3018);
        assertThat(records).extracting(ComicRetrievalRecord::getAttempts).containsExactly(1, 1, 2);
        assertThat(repository.getRecords(null, null, today, today, 10)).extracting(ComicRetrievalRecord::getStatus).containsExactly(SUCCESS);
    }

    @Test
    void aNumberedStripsSuccessReplacesItsFailure() {
        LocalDate date = LocalDate.of(2016, 7, 22);
        JsonRetrievalStatusRepository repository = repository();
        repository.saveRecord(failedStrip(2840));

        repository.saveRecord(ComicRetrievalRecord.success(7, "Freefall", date, "freefall", 100, 2000L).toBuilder().stripNumber(2840).build());

        assertThat(repository.getRecords(null, null, null, null, 10)).singleElement().satisfies(saved -> {
            assertThat(saved.getComicDate()).isEqualTo(date);
            assertThat(saved.getAttempts()).isEqualTo(2);
            assertThat(saved.getFirstFailure().status()).isEqualTo(NETWORK_ERROR);
        });
    }

    private static ComicRetrievalRecord failedStrip(int number) {
        return ComicRetrievalRecord.stripFailure(7, "Freefall", number, "freefall", NETWORK_ERROR, "no image", 10, null);
    }

    @Test
    void readsRecordsWrittenWithoutTheAttemptHistory() throws Exception {
        writeRecord("\"status\": \"NETWORK_ERROR\"");

        assertThat(repository().getRecords(null, null, null, null, 10)).singleElement().satisfies(read -> {
            assertThat(read.getAttempts()).isNull();
            assertThat(read.getFirstFailure()).isNull();
        });
    }

    @Test
    void attemptHistorySurvivesAReload() {
        JsonRetrievalStatusRepository repository = repository();
        repository.saveRecord(attempt(RATE_LIMITED));
        repository.saveRecord(attempt(SUCCESS));

        assertThat(repository().getRecords(null, null, null, null, 10)).singleElement().satisfies(read -> {
            assertThat(read.getAttempts()).isEqualTo(2);
            assertThat(read.getFirstFailure()).isEqualTo(new FirstFailure(RATE_LIMITED, OffsetDateTime.parse("2026-10-02T16:00:00Z")));
        });
    }

    private JsonRetrievalStatusRepository repository() {
        return new JsonRetrievalStatusRepository(GsonUtils.createGson(), CacheProperties.builder().location(cacheRoot.toString()).build(), CLOCK);
    }

    private void writeRecord(String fields) throws IOException {
        Files.writeString(cacheRoot.resolve("retrieval-status.json"), """
                {"records": [{"id": "Garfield_2026-10-01", "comicName": "Garfield", "comicDate": "2026-10-01", %s}]}
                """.formatted(fields));
    }

    private static ComicRetrievalRecord attempt(ComicRetrievalStatus status) {
        LocalDate date = LocalDate.of(2026, 10, 1);
        return status == SUCCESS
                ? ComicRetrievalRecord.success(7, "Garfield", date, "gocomics", 100, 2000L)
                : ComicRetrievalRecord.failure(7, "Garfield", date, "gocomics", status, "failed", 100, null);
    }

    private static OffsetDateTime at(int hour) {
        return OffsetDateTime.parse("2026-10-02T01:00:00Z").plusHours(hour);
    }

    @Test
    void recordsSavedWhileTheFileCannotBeReadAreAddedToItLater() throws Exception {
        repository().saveRecord(attempt(RATE_LIMITED).toBuilder().attemptedAt(at(0)).build());
        repository().saveRecord(ComicRetrievalRecord.success(8, "Dilbert", LocalDate.of(2026, 10, 1), "gocomics", 100, 2000L));
        Path file = cacheRoot.resolve("retrieval-status.json");
        String before = Files.readString(file);
        JsonRetrievalStatusRepository repository = repository();

        setReadable(file, false);
        repository.saveRecord(attempt(NETWORK_ERROR).toBuilder().attemptedAt(at(1)).build());
        repository.saveRecord(attempt(SUCCESS).toBuilder().attemptedAt(at(2)).build());
        ComicRetrievalRecord deleted = ComicRetrievalRecord.success(9, "Luann", LocalDate.of(2026, 10, 1), "gocomics", 100, 2000L);
        repository.saveRecord(deleted);
        assertThat(repository.deleteRecord(deleted.getId())).isTrue();
        assertThat(repository.getRecords(null, null, null, null, 10)).extracting(ComicRetrievalRecord::getComicName).containsExactly("Garfield");

        setReadable(file, true);
        assertThat(Files.readString(file)).isEqualTo(before);
        assertThat(repository.getRecords(null, null, null, null, 10)).extracting(ComicRetrievalRecord::getComicName)
                .containsExactlyInAnyOrder("Garfield", "Dilbert");
        // Saved as well, with the history a readable file would have given it
        assertThat(repository().getRecords("Garfield", null, null, null, 10)).singleElement().satisfies(read -> {
            assertThat(read.getStatus()).isEqualTo(SUCCESS);
            assertThat(read.getAttempts()).isEqualTo(3);
            assertThat(read.getFirstFailure()).isEqualTo(new FirstFailure(RATE_LIMITED, at(0)));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"{not json", "null", "{\"records\": null}"})
    void aCorruptFileIsKeptAsideWhenANewOneIsSaved(String content) throws Exception {
        Files.writeString(cacheRoot.resolve("retrieval-status.json"), content);

        repository().saveRecord(attempt(SUCCESS));

        assertThat(repository().getRecords(null, null, null, null, 10)).hasSize(1);
        try (Stream<Path> files = Files.list(cacheRoot)) {
            assertThat(files.filter(file -> file.getFileName().toString().startsWith("retrieval-status.json.corrupt-"))).singleElement()
                    .satisfies(aside -> assertThat(Files.readString(aside)).isEqualTo(content));
        }
    }

    record Operation(String label, Consumer<JsonRetrievalStatusRepository> run) {
        @Override
        public String toString() {
            return label;
        }
    }

    static Stream<Operation> operations() {
        return Stream.of(
                new Operation("getRecord", repository -> repository.getRecord("7_2026-10-01")),
                new Operation("getRecords", repository -> repository.getRecords(null, null, null, null, 10)),
                new Operation("deleteRecord", repository -> repository.deleteRecord("7_2026-10-01")),
                new Operation("purgeOldRecords", repository -> repository.purgeOldRecords(30)));
    }

    @ParameterizedTest
    @MethodSource("operations")
    void aRecordIsNotSavedWhileAnotherOperationUsesTheRecords(Operation operation) throws Exception {
        MeetingList records = new MeetingList();
        Gson gson = GsonUtils.createGsonBuilder().registerTypeAdapter(ComicRetrievalRecordStorage.class, (JsonDeserializer<ComicRetrievalRecordStorage>) (_, _, _) -> {
            ComicRetrievalRecordStorage storage = new ComicRetrievalRecordStorage();
            storage.setRecords(records);
            return storage;
        }).create();
        Files.writeString(cacheRoot.resolve("retrieval-status.json"), "{}");
        JsonRetrievalStatusRepository repository = new JsonRetrievalStatusRepository(gson, CacheProperties.builder().location(cacheRoot.toString()).build(), CLOCK);
        repository.saveRecord(attempt(NETWORK_ERROR));
        records.meeting = new CyclicBarrier(2);

        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            // In this order: a save already under way holds off the others when they load the records
            Future<?> other = threads.submit(() -> operation.run().accept(repository));
            assertThat(records.inUse.await(5, TimeUnit.SECONDS)).isTrue();
            Future<?> save = threads.submit(() -> repository.saveRecord(attempt(SUCCESS)));
            other.get();
            save.get();
        }

        assertThat(records.met).isFalse();
    }

    /**
     * Once {@code meeting} is set, a thread using the list waits in it for a second one. Two threads only meet there when nothing keeps them apart.
     */
    private static final class MeetingList extends ArrayList<ComicRetrievalRecord> {
        private final transient CountDownLatch inUse = new CountDownLatch(1);
        private transient volatile CyclicBarrier meeting;
        private volatile boolean met;

        @Override
        public Stream<ComicRetrievalRecord> stream() {
            meet();
            return super.stream();
        }

        @Override
        public boolean removeIf(Predicate<? super ComicRetrievalRecord> filter) {
            meet();
            return super.removeIf(filter);
        }

        private void meet() {
            if (meeting == null || met) {
                return;
            }
            inUse.countDown();
            try {
                meeting.await(500, TimeUnit.MILLISECONDS);
                met = true;
            } catch (TimeoutException | BrokenBarrierException _) {
                // Alone in the list, as it should be. The barrier stays broken, so later calls don't wait
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static void setReadable(Path file, boolean readable) throws IOException {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(readable ? "rw-------" : "---------"));
    }
}
