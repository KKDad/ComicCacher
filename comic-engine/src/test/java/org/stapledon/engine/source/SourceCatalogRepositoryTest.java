package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.source.SourceCatalogRepository.MergeResult;
import org.stapledon.engine.source.SourceCatalogRepository.ThumbnailEvent;
import org.stapledon.engine.source.SourceCatalogState.Entry;
import org.stapledon.engine.source.SourceCatalogState.SourceEntries;

class SourceCatalogRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-09-28T11:00:00Z");

    @TempDir
    Path cacheRoot;

    private CacheProperties cacheProperties;

    @BeforeEach
    void setUp() {
        cacheProperties = CacheProperties.builder().location(cacheRoot.toString()).build();
    }

    private SourceCatalogRepository repository(Instant now) {
        return new SourceCatalogRepository(cacheProperties, GsonUtils.createGson(), Clock.fixed(now, ZoneOffset.UTC));
    }

    private static SourceCatalogEntry entry(String identifier, String name) {
        return new SourceCatalogEntry(identifier, name, "Author", "https://img.example/" + identifier + ".png", null);
    }

    @Test
    void mergeAddsEntriesAndRecordsTheRefresh() {
        SourceCatalogRepository repository = repository(NOW);

        MergeResult result = repository.merge("gocomics", List.of(entry("a", "A"), entry("b", "B")));

        assertThat(result).isEqualTo(new MergeResult(2, 2, 0, 0));
        SourceEntries stored = repository.find("gocomics").orElseThrow();
        assertThat(stored.getLastRefreshed()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertThat(stored.getLastError()).isNull();
        assertThat(stored.getEntries()).containsOnlyKeys("a", "b");
        assertThat(stored.getEntries().get("a").getFirstSeen()).isEqualTo(stored.getLastRefreshed());
    }

    @Test
    void mergeMarksMissingEntriesRemovedAndBringsThemBack() {
        repository(NOW).merge("gocomics", List.of(entry("a", "A"), entry("b", "B")));

        SourceCatalogRepository later = repository(NOW.plusSeconds(3600));
        MergeResult dropped = later.merge("gocomics", List.of(entry("a", "A renamed")));
        assertThat(dropped).isEqualTo(new MergeResult(1, 0, 1, 0));
        Entry b = later.find("gocomics").orElseThrow().getEntries().get("b");
        assertThat(b.getRemovedAt()).isNotNull();
        assertThat(later.find("gocomics").orElseThrow().getEntries().get("a").getName()).isEqualTo("A renamed");

        MergeResult back = later.merge("gocomics", List.of(entry("a", "A"), entry("b", "B")));
        assertThat(back).isEqualTo(new MergeResult(2, 0, 0, 1));
        assertThat(later.find("gocomics").orElseThrow().getEntries().get("b").getRemovedAt()).isNull();
    }

    @Test
    void mergeKeepsTheCatalogStartDate() {
        SourceCatalogRepository repository = repository(NOW);

        repository.merge("comicskingdom", List.of(new SourceCatalogEntry("wannabe", "Wannabe", null, null, LocalDate.of(2024, 1, 14))));

        Entry wannabe = repository.find("comicskingdom").orElseThrow().getEntries().get("wannabe");
        assertThat(wannabe.getStartDate()).isEqualTo(LocalDate.of(2024, 1, 14));
        assertThat(wannabe.getStartCheckedAt()).isNotNull();
    }

    @Test
    void failureKeepsTheCatalog() {
        SourceCatalogRepository repository = repository(NOW);
        repository.merge("gocomics", List.of(entry("a", "A")));

        repository.recordFailure("gocomics", "HTTP 503");

        SourceEntries stored = repository.find("gocomics").orElseThrow();
        assertThat(stored.getLastError()).isEqualTo("HTTP 503");
        assertThat(stored.getEntries()).containsOnlyKeys("a");
    }

    @Test
    void recordStartUpdatesAListedEntryOnly() {
        SourceCatalogRepository repository = repository(NOW);
        repository.merge("freefall", List.of(entry("freefall", "Freefall")));

        repository.recordStart("freefall", "freefall", StartInfo.ofStripNumber(1));
        repository.recordStart("freefall", "unknown", StartInfo.ofStripNumber(5));

        assertThat(repository.find("freefall").orElseThrow().getEntries()).containsOnlyKeys("freefall");
        assertThat(repository.find("freefall").orElseThrow().getEntries().get("freefall").getStartStripNumber()).isEqualTo(1);
    }

    @Test
    void stateSurvivesARestart() throws IOException {
        repository(NOW).merge("gocomics", List.of(entry("a", "A")));
        assertThat(Files.exists(cacheRoot.resolve(SourceCatalogRepository.FILENAME))).isTrue();

        SourceCatalogRepository reloaded = repository(NOW);

        assertThat(reloaded.find("gocomics").orElseThrow().getEntries().get("a").getName()).isEqualTo("A");
    }

    @Test
    void corruptFileStartsEmpty() throws IOException {
        Files.writeString(cacheRoot.resolve(SourceCatalogRepository.FILENAME), "{not json");

        assertThat(repository(NOW).find("gocomics")).isEmpty();
        try (Stream<Path> files = Files.list(cacheRoot)) {
            assertThat(files).singleElement().satisfies(aside -> assertThat(aside.getFileName().toString()).startsWith("source-catalog.json.corrupt-"));
        }
    }

    @Test
    void findReturnsACopy() {
        SourceCatalogRepository repository = repository(NOW);
        repository.merge("gocomics", List.of(entry("a", "A")));

        repository.find("gocomics").orElseThrow().getEntries().get("a").setName("changed");

        assertThat(repository.find("gocomics").orElseThrow().getEntries().get("a").getName()).isEqualTo("A");
    }

    @Test
    void mergeKeepsDetailsTheCatalogCarriesAndRefreshesThem() {
        SourceCatalogRepository repository = repository(NOW);
        repository.merge("ck", List.of(new SourceCatalogEntry("a", "A", null, null, null, new CatalogDetails("Old", List.of("Humor")))));

        repository.merge("ck", List.of(new SourceCatalogEntry("a", "A", null, null, null, new CatalogDetails("New", List.of("Drama")))));

        var stored = repository.find("ck").orElseThrow().getEntries().get("a");
        assertThat(stored.getDescription()).isEqualTo("New");
        assertThat(stored.getTags()).containsExactly("Drama");
    }

    @Test
    void mergeLeavesFetchedDetailsAlone() {
        SourceCatalogRepository repository = repository(NOW);
        repository.merge("gocomics", List.of(entry("a", "A")));
        repository.recordDetails("gocomics", "a", new CatalogDetails("Read from its page", List.of("Classics")), OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC).plusDays(40));

        repository.merge("gocomics", List.of(entry("a", "A")));

        var stored = repository.find("gocomics").orElseThrow().getEntries().get("a");
        assertThat(stored.getDescription()).isEqualTo("Read from its page");
        assertThat(stored.getDetailsExpireAt()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC).plusDays(40));
    }

    @Test
    void hasDueWorkReadsOnlyTheStoredCatalog() {
        SourceCatalogRepository repository = repository(NOW);
        repository.merge("gocomics", List.of(entry("a", "A")));

        // The thumbnail was never downloaded
        assertThat(repository.hasDueWork(Set.of(), Duration.ofDays(7))).isTrue();

        repository.recordThumbnail("gocomics", "a", ThumbnailEvent.SAVED);
        assertThat(repository.hasDueWork(Set.of(), Duration.ofDays(7))).isFalse();
        // Details are only due for sources that fetch them
        assertThat(repository.hasDueWork(Set.of("gocomics"), Duration.ofDays(7))).isTrue();

        repository.recordDetails("gocomics", "a", null, OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC).plusDays(1));
        assertThat(repository.hasDueWork(Set.of("gocomics"), Duration.ofDays(7))).isFalse();
        assertThat(repository(NOW.plus(Duration.ofDays(1))).hasDueWork(Set.of("gocomics"), Duration.ofDays(7))).isTrue();

        repository.recordThumbnail("gocomics", "a", ThumbnailEvent.DELETED);
        assertThat(repository.hasDueWork(Set.of(), Duration.ofDays(7))).isTrue();
    }

    @Test
    void detailsAndThumbnailsSurviveARestart() {
        SourceCatalogRepository repository = repository(NOW);
        repository.merge("gocomics", List.of(entry("a", "A")));
        repository.recordDetails("gocomics", "a", new CatalogDetails("About A", List.of("Classics")), OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC).plusDays(40));
        repository.recordThumbnail("gocomics", "a", ThumbnailEvent.SAVED);

        var reloaded = repository(NOW).find("gocomics").orElseThrow().getEntries().get("a");

        assertThat(reloaded.getDescription()).isEqualTo("About A");
        assertThat(reloaded.getTags()).containsExactly("Classics");
        assertThat(reloaded.getThumbnailSavedAt()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
    }

    @Test
    void anUnreadableFileIsKeptAndItsContentReplacesWhatWasMergedMeanwhile() throws IOException {
        repository(NOW).merge("gocomics", List.of(entry("a", "A")));
        Path file = cacheRoot.resolve(SourceCatalogRepository.FILENAME);
        String before = Files.readString(file);
        SourceCatalogRepository repository = repository(NOW);

        setReadable(file, false);
        repository.merge("gocomics", List.of(entry("b", "B")));
        assertThat(repository.find("gocomics").orElseThrow().getEntries()).containsOnlyKeys("b");

        setReadable(file, true);
        assertThat(Files.readString(file)).isEqualTo(before);
        assertThat(repository.find("gocomics").orElseThrow().getEntries()).containsOnlyKeys("a");
        repository.merge("gocomics", List.of(entry("a", "A"), entry("b", "B")));
        assertThat(repository(NOW).find("gocomics").orElseThrow().getEntries()).containsOnlyKeys("a", "b");
    }

    private static void setReadable(Path file, boolean readable) throws IOException {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(readable ? "rw-------" : "---------"));
    }
}
