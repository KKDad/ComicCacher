package org.stapledon.common.util;

import com.google.gson.JsonParseException;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.function.Function;

/**
 * One JSON file that holds state which exists nowhere else, read so that a failed read never looks like an empty file: the next save would
 * then replace everything in it.
 * <ul>
 * <li><b>Missing:</b> {@link #read()} is empty.</li>
 * <li><b>Corrupt</b> (the parser throws or returns null): the file is moved to a {@code <name>.corrupt-<UTC timestamp>} sibling and
 * {@link #read()} is empty. If it can't be moved, it counts as unreadable.</li>
 * <li><b>Unreadable:</b> {@link #read()} throws, and {@link #write} refuses until a later read works.</li>
 * </ul>
 * Owners keep their own cache and locks. While {@link #isUnreadable()} they work from memory and call {@link #read()} again on the next use.
 * Failures are logged here, once per outage, so owners don't log them again.
 */
@Slf4j
public final class JsonStateFile<T> {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");

    private final Path file;
    private final Function<String, T> parser;

    private volatile boolean unreadable;

    /**
     * A state file whose text {@code parser} turns into its content. The parser throws or returns null for a corrupt document.
     */
    public JsonStateFile(Path file, Function<String, T> parser) {
        this.file = file;
        this.parser = parser;
    }

    /**
     * The file's content, or empty when there is no file or it was corrupt and has been moved aside. Throws when it can't be read.
     */
    public synchronized Optional<T> read() throws IOException {
        Optional<T> content;
        try {
            content = parseOrMoveAside();
        } catch (NoSuchFileException _) {
            // Asking whether the file exists first would report an unreachable file as missing
            content = Optional.empty();
        } catch (IOException e) {
            if (unreadable) {
                log.debug("Still can't read {}: {}", file, e.toString());
            } else {
                log.error("Can't read {}; working from memory, and not writing the file until it can be read", file, e);
            }
            unreadable = true;
            throw e;
        }
        if (unreadable) {
            log.info("{} can be read again", file);
            unreadable = false;
        }
        return content;
    }

    /**
     * True when the last read failed, so the file may hold data that isn't in memory.
     */
    public boolean isUnreadable() {
        return unreadable;
    }

    /**
     * Replaces the file atomically. Throws when the last read failed, leaving the file as it is.
     */
    public synchronized void write(String json) throws IOException {
        if (unreadable) {
            throw new IOException("Not overwriting " + file + ": it couldn't be read");
        }
        NfsFileOperations.atomicWrite(file, json);
    }

    private Optional<T> parseOrMoveAside() throws IOException {
        // The whole file first: Gson reports an I/O error while parsing a stream as a syntax error, which would pass for corruption
        try {
            T content = parser.apply(NfsFileOperations.readAsString(file));
            return Optional.of(Optional.ofNullable(content).orElseThrow(() -> new JsonParseException("The document is empty")));
        } catch (RuntimeException | CharacterCodingException e) {
            moveAside(e);
            return Optional.empty();
        }
    }

    private void moveAside(Exception cause) throws IOException {
        Path aside = file.resolveSibling(file.getFileName() + ".corrupt-" + OffsetDateTime.now(ZoneOffset.UTC).format(TIMESTAMP));
        try {
            Files.move(file, aside);
        } catch (IOException e) {
            e.addSuppressed(cause);
            throw new IOException(file + " is corrupt and couldn't be moved to " + aside, e);
        }
        log.error("{} is corrupt; moved it to {} and starting empty", file, aside, cause);
    }
}
