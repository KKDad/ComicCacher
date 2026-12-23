package org.stapledon.engine.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.Gson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.stream.Stream;

import org.stapledon.common.config.CacheProperties;
import org.stapledon.common.util.GsonUtils;

class StripNumberIndexServiceTest {

    @TempDir
    Path tempDir;

    private final Gson gson = GsonUtils.createGson();
    private StripNumberIndexService indexService;

    @BeforeEach
    void setUp() {
        indexService = new StripNumberIndexService(gson, CacheProperties.builder().location(tempDir.toString()).build());
    }

    @Test
    void aStripNumberThatIsNotSavedIsNotKeptInMemory() throws IOException {
        indexService.addStripNumberToIndex(1, "TestComic", 1);
        Path comicDir = tempDir.resolve("TestComic");

        permissions(comicDir, "r-x------");
        assertThatThrownBy(() -> indexService.addStripNumberToIndex(1, "TestComic", 2)).isInstanceOf(RuntimeException.class);
        permissions(comicDir, "rwx------");

        assertThat(indexService.getDownloadedStripNumbers(1, "TestComic")).containsExactly(1);
    }

    @Test
    void stripNumbersAddedWhileTheIndexCannotBeReadAreAddedToItLater() throws IOException {
        Path index = Files.writeString(Files.createDirectory(tempDir.resolve("TestComic")).resolve("downloaded-strips.json"), "[1, 2]");

        permissions(index, "---------");
        indexService.addStripNumberToIndex(1, "TestComic", 3);
        assertThat(indexService.getDownloadedStripNumbers(1, "TestComic")).containsExactly(3);

        permissions(index, "rw-------");
        assertThat(Files.readString(index)).isEqualTo("[1, 2]");
        assertThat(indexService.getDownloadedStripNumbers(1, "TestComic")).containsExactlyInAnyOrder(1, 2, 3);
        indexService.addStripNumberToIndex(1, "TestComic", 4);
        assertThat(gson.fromJson(Files.readString(index), int[].class)).containsExactly(1, 2, 3, 4);
    }

    @Test
    void aCorruptStripIndexIsKeptAside() throws IOException {
        Path comicDir = Files.createDirectory(tempDir.resolve("TestComic"));
        Files.writeString(comicDir.resolve("downloaded-strips.json"), "[1, 2");

        indexService.addStripNumberToIndex(1, "TestComic", 3);

        try (Stream<Path> files = Files.list(comicDir)) {
            assertThat(files.filter(file -> file.getFileName().toString().startsWith("downloaded-strips.json.corrupt-"))).singleElement()
                    .satisfies(aside -> assertThat(Files.readString(aside)).isEqualTo("[1, 2"));
        }
    }

    @Test
    void invalidateCacheReadsTheFileAgain() throws IOException {
        indexService.addStripNumberToIndex(1, "TestComic", 1);
        Files.writeString(tempDir.resolve("TestComic/downloaded-strips.json"), "[7]");
        assertThat(indexService.getDownloadedStripNumbers(1, "TestComic")).containsExactly(1);

        indexService.invalidateCache(1);

        assertThat(indexService.getDownloadedStripNumbers(1, "TestComic")).containsExactly(7);
    }

    private static void permissions(Path path, String permissions) throws IOException {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions));
    }

    @Test
    void anAskUnderTheOldNameAfterARenameDoesNotLoseTheNumbers() throws IOException {
        Files.createDirectories(tempDir.resolve("OldName"));
        indexService.addStripNumberToIndex(1, "OldName", 1);
        Files.move(tempDir.resolve("OldName"), tempDir.resolve("NewName"));
        indexService.invalidateCache(1);

        assertThat(indexService.getDownloadedStripNumbers(1, "OldName")).isEmpty();

        assertThat(indexService.getDownloadedStripNumbers(1, "NewName")).containsExactly(1);
    }
}
