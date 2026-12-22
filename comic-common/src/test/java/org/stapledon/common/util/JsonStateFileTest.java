package org.stapledon.common.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class JsonStateFileTest {

    private static final String CONTENT = "{\"a\": 1}";

    @TempDir
    Path tempDir;

    private final Logger logger = (Logger) LoggerFactory.getLogger(JsonStateFile.class);
    private final ListAppender<ILoggingEvent> logged = new ListAppender<>();

    private Path directory;
    private Path path;
    private JsonStateFile<Map<String, Integer>> file;

    @BeforeEach
    void setUp() throws IOException {
        directory = Files.createDirectory(tempDir.resolve("cache"));
        path = directory.resolve("state.json");
        file = new JsonStateFile<>(path, json -> new Gson().fromJson(json, new TypeToken<Map<String, Integer>>() {
        }));
        logged.start();
        logger.addAppender(logged);
    }

    @AfterEach
    void tearDown() throws IOException {
        logger.detachAppender(logged);
        permissions(directory, "rwx------");
    }

    @Test
    void aMissingFileIsEmptyAndCanBeWritten() throws IOException {
        assertThat(file.read()).isEmpty();

        file.write(CONTENT);

        assertThat(file.read()).contains(Map.of("a", 1));
        assertThat(logged.list).isEmpty();
    }

    static Stream<byte[]> corruptContent() {
        return Stream.concat(
                Stream.of("{not json", "", "null", "[1, 2]", "{\"a\": 1", CONTENT + "}").map(text -> text.getBytes(StandardCharsets.UTF_8)),
                Stream.of(new byte[] {'{', (byte) 0xC3, '}'}));
    }

    @ParameterizedTest
    @MethodSource("corruptContent")
    void aCorruptFileIsMovedAside(byte[] content) throws IOException {
        Files.write(path, content);

        assertThat(file.read()).isEmpty();
        file.write(CONTENT);

        Path aside = asideFiles().getFirst();
        assertThat(asideFiles()).hasSize(1);
        assertThat(Files.readAllBytes(aside)).isEqualTo(content);
        assertThat(Files.readString(path)).isEqualTo(CONTENT);
        assertThat(errors()).singleElement().satisfies(event -> assertThat(event.getFormattedMessage()).contains(path + " is corrupt", aside.toString()));
    }

    @Test
    void noCacheScanMatchesTheNameOfAFileMovedAside() throws IOException {
        Files.writeString(path, "");

        file.read();

        // The scans pick files by these endings: strips and other images, sidecars and metrics snapshots, job logs
        assertThat(asideFiles().getFirst().getFileName().toString()).matches("state\\.json\\.corrupt-\\d{8}T\\d{6}Z")
                .doesNotEndWith(".json").doesNotEndWith(".png").doesNotEndWith(".log");
    }

    @Test
    void anUnreadableFileIsNeverOverwrittenAndReadsAgainLater() throws IOException {
        Files.writeString(path, CONTENT);
        permissions(path, "---------");

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(file::read).isInstanceOf(IOException.class);
        }
        assertThat(file.isUnreadable()).isTrue();
        assertThatThrownBy(() -> file.write("{}")).isInstanceOf(IOException.class);

        permissions(path, "rw-------");
        assertThat(Files.readString(path)).isEqualTo(CONTENT);
        assertThat(file.read()).contains(Map.of("a", 1));
        assertThat(file.isUnreadable()).isFalse();
        file.write("{}");
        assertThat(Files.readString(path)).isEqualTo("{}");
        assertThat(errors()).as("one error for the whole outage").hasSize(1);
    }

    @Test
    void aDirectoryInPlaceOfTheFileIsUnreadableNotCorrupt() throws IOException {
        Files.createDirectory(path);

        assertThatThrownBy(file::read).isInstanceOf(IOException.class);

        assertThat(path).isDirectory();
        assertThat(asideFiles()).isEmpty();
    }

    @Test
    void aFileThatCannotBeReachedIsUnreadableNotMissing() throws IOException {
        Files.writeString(path, CONTENT);
        permissions(directory, "---------");

        assertThatThrownBy(file::read).isInstanceOf(IOException.class);
        assertThat(file.isUnreadable()).isTrue();
    }

    @Test
    void aCorruptFileThatCannotBeMovedCountsAsUnreadable() throws IOException {
        Files.writeString(path, "{not json");
        permissions(directory, "r-x------");

        assertThatThrownBy(file::read).isInstanceOf(IOException.class).hasMessageContaining("is corrupt and couldn't be moved");
        assertThat(file.isUnreadable()).isTrue();

        permissions(directory, "rwx------");
        assertThatThrownBy(() -> file.write("{}")).isInstanceOf(IOException.class);
        assertThat(file.read()).isEmpty();
        assertThat(asideFiles()).hasSize(1);
    }

    private List<Path> asideFiles() throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(p -> !p.equals(path)).toList();
        }
    }

    private List<ILoggingEvent> errors() {
        return logged.list.stream().filter(event -> event.getLevel() == Level.ERROR).toList();
    }

    private static void permissions(Path target, String permissions) throws IOException {
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString(permissions));
    }
}
