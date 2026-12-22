package org.stapledon.engine.validation.hasher;

import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;

/**
 * Average Hash (aHash) implementation for duplicate image detection.
 * Fast perceptual hash that detects visually similar images even if bytes
 * differ.
 *
 * Algorithm:
 * 1. Resize image to 8x8 grayscale
 * 2. Calculate average pixel value
 * 3. For each pixel: set bit to 1 if above average, 0 if below
 * 4. Convert resulting 64 bits to hex string
 *
 * Good for catching re-encoded duplicates and minor variations.
 */
@Component("averageImageHasher")
public class AverageImageHasher extends PerceptualImageHasher {

    public AverageImageHasher() {
        super("average", HASH_SIZE);
    }

    @Override
    protected long hashBits(BufferedImage grayscale) {
        int sum = 0;
        for (int y = 0; y < HASH_SIZE; y++) {
            for (int x = 0; x < HASH_SIZE; x++) {
                sum += grayscale.getRGB(x, y) & 0xFF;
            }
        }
        int average = sum / (HASH_SIZE * HASH_SIZE);

        long hash = 0;
        for (int y = 0; y < HASH_SIZE; y++) {
            for (int x = 0; x < HASH_SIZE; x++) {
                int pixel = grayscale.getRGB(x, y) & 0xFF;
                if (pixel > average) {
                    hash |= 1L << (y * HASH_SIZE + x);
                }
            }
        }
        return hash;
    }
}
