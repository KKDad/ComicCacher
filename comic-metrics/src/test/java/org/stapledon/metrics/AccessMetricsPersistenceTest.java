package org.stapledon.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import org.stapledon.common.util.GsonUtils;
import org.stapledon.metrics.collector.AccessMetricsCollector;
import org.stapledon.metrics.dto.AccessMetricsData.ComicAccessMetrics;
import org.stapledon.metrics.repository.AccessMetricsRepository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The collector and its repository against real files that can't be read or parsed.
 */
class AccessMetricsPersistenceTest {

    private static final String SAVED = """
            {"comicMetrics": {
              "Garfield": {"comicName": "Garfield", "accessCount": 10, "lastAccess": "2020-01-01T00:00:00Z", "totalAccessTimeMs": 100, "cacheHits": 8, "cacheMisses": 2},
              "Luann": {"comicName": "Luann", "accessCount": 4, "lastAccess": "2020-01-01T00:00:00Z", "totalAccessTimeMs": 40, "cacheHits": 4, "cacheMisses": 0}}}
            """;

    @TempDir
    Path cacheRoot;

    @Test
    void accessesCountedWhileTheFileCannotBeReadAreAddedToItsHistoryOnce() throws IOException {
        Path file = Files.writeString(cacheRoot.resolve("access-metrics.json"), SAVED);
        setReadable(file, false);
        AccessMetricsRepository repository = repository();
        AccessMetricsCollector collector = new AccessMetricsCollector(repository, 2);
        collector.init();
        collector.trackAccess("Garfield", true, 5);
        collector.trackAccess("Garfield", false, 5);
        assertThat(repository.get().getComicMetrics()).isEmpty();

        setReadable(file, true);
        assertThat(Files.readString(file)).isEqualTo(SAVED);
        // A page showing the metrics may be what reads the file again
        assertThat(repository.get().getComicMetrics()).containsOnlyKeys("Garfield", "Luann");
        collector.persistAccessMetrics();
        collector.persistAccessMetrics();

        var saved = repository().get().getComicMetrics();
        ComicAccessMetrics garfield = saved.get("Garfield");
        assertThat(garfield.getAccessCount()).isEqualTo(12);
        assertThat(garfield.getTotalAccessTimeMs()).isEqualTo(110);
        assertThat(garfield.getCacheHits()).isEqualTo(9);
        assertThat(garfield.getCacheMisses()).isEqualTo(3);
        assertThat(garfield.getLastAccess()).isGreaterThan("2026");
        assertThat(saved.get("Luann").getAccessCount()).isEqualTo(4);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{not json", "", "null", "{\"comicMetrics\": null}"})
    void aCorruptFileIsKeptAside(String content) throws IOException {
        Files.writeString(cacheRoot.resolve("access-metrics.json"), content);
        AccessMetricsCollector collector = new AccessMetricsCollector(repository(), 1);
        collector.init();

        collector.trackAccess("Garfield", true, 5);

        assertThat(repository().get().getComicMetrics()).containsOnlyKeys("Garfield");
        try (Stream<Path> files = Files.list(cacheRoot)) {
            assertThat(files.filter(file -> file.getFileName().toString().startsWith("access-metrics.json.corrupt-"))).singleElement()
                    .satisfies(aside -> assertThat(Files.readString(aside)).isEqualTo(content));
        }
    }

    private AccessMetricsRepository repository() {
        return new AccessMetricsRepository(GsonUtils.createGson(), cacheRoot.toString());
    }

    private static void setReadable(Path file, boolean readable) throws IOException {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(readable ? "rw-------" : "---------"));
    }
}
