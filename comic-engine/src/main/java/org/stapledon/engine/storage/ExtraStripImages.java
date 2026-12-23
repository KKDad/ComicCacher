package org.stapledon.engine.storage;

import org.stapledon.common.dto.StripImage;
import org.stapledon.common.dto.StripImageData;
import org.stapledon.common.util.ImageUtils;
import org.stapledon.common.util.NfsFileOperations;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

/**
 * The images of a strip after its first. The first is {@code 2026/2026-12-23.png}; these are {@code 2026/2026-12-23/02.png}, {@code 03.png} and so on. In a
 * folder of their own they stay out of the scans that take every image in a year folder for a strip.
 */
@Slf4j
public final class ExtraStripImages {

    private ExtraStripImages() {
    }

    /**
     * The file of a strip's image by its number, counted from 1, given the file of the first.
     */
    static Path file(Path firstImage, int number) {
        return number == 1 ? firstImage : directory(firstImage).resolve(String.format("%02d.png", number));
    }

    /**
     * Writes the images after the first, replacing any an interrupted save left. Leaves none behind when one can't be written.
     */
    static void write(Path firstImage, List<StripImageData> images) throws IOException {
        delete(firstImage);
        if (images.isEmpty()) {
            return;
        }
        try {
            Files.createDirectories(directory(firstImage));
            int number = 2;
            for (StripImageData image : images) {
                NfsFileOperations.atomicWrite(file(firstImage, number++), image.imageData());
            }
        } catch (IOException e) {
            delete(firstImage);
            throw e;
        }
    }

    /**
     * Deletes the images after the first. What can't be deleted is logged, and replaced or ignored by the next save.
     */
    static void delete(Path firstImage) {
        Path directory = directory(firstImage);
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        } catch (IOException | UncheckedIOException e) {
            log.warn("Could not delete all of {}: {}", directory, e.toString());
        }
    }

    /**
     * Measures the images after the first from their files, for a strip whose sidecar is missing. Their alt text was only in the sidecar, so it is gone.
     */
    public static List<StripImage> measure(Path firstImage) throws IOException {
        List<StripImage> images = new ArrayList<>();
        if (Files.isDirectory(directory(firstImage))) {
            for (int number = 2; Files.exists(file(firstImage, number)); number++) {
                ImageUtils.Dimensions size = ImageUtils.readDimensions(file(firstImage, number).toFile());
                images.add(new StripImage(size.width(), size.height(), null));
            }
        }
        return images;
    }

    private static Path directory(Path firstImage) {
        return firstImage.resolveSibling(ImageUtils.stripExtension(firstImage.getFileName().toString()));
    }
}
