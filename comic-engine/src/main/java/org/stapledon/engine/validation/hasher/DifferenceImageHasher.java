package org.stapledon.engine.validation.hasher;

import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;

/**
 * Difference Hash (dHash) implementation for duplicate image detection.
 * Fast perceptual hash that's more robust than aHash to slight modifications.
 *
 * Algorithm:
 * 1. Resize image to 9x8 grayscale (one extra column)
 * 2. For each row, compare adjacent pixels
 * 3. Set bit to 1 if left pixel > right pixel, 0 otherwise
 * 4. Convert resulting 64 bits to hex string
 *
 * Best balance of speed and duplicate detection for comics.
 * Recommended default for comic duplicate detection.
 */
@Component("differenceImageHasher")
public class DifferenceImageHasher extends PerceptualImageHasher {

    public DifferenceImageHasher() {
        // One extra column, so each of the eight bits has a right-hand neighbour
        super("difference", HASH_SIZE + 1);
    }

    @Override
    protected long hashBits(BufferedImage grayscale) {
        long hash = 0;
        for (int y = 0; y < HASH_SIZE; y++) {
            for (int x = 0; x < HASH_SIZE; x++) {
                int leftPixel = grayscale.getRGB(x, y) & 0xFF;
                int rightPixel = grayscale.getRGB(x + 1, y) & 0xFF;
                if (leftPixel > rightPixel) {
                    hash |= 1L << (y * HASH_SIZE + x);
                }
            }
        }
        return hash;
    }
}
