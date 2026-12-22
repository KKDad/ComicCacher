package org.stapledon.engine.validation.hasher;

import lombok.RequiredArgsConstructor;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HexFormat;
import javax.imageio.ImageIO;

import org.stapledon.common.service.ImageHasher;

/**
 * Base for perceptual hashes, which match images that look alike even when their bytes differ. Shrinks the image to a tiny grayscale one, which the
 * subclass turns into 64 bits, returned as 16 hex digits.
 *
 * <p>The hashes are stored, so any change to the scaling, the bits or the format stops old strips from matching.
 */
@Slf4j
@ToString
@RequiredArgsConstructor
abstract class PerceptualImageHasher implements ImageHasher {

    /** Rows of the shrunken image, and bits taken from each row. */
    protected static final int HASH_SIZE = 8;

    /** The hash's name, for logs. */
    private final String name;
    /** Columns of the shrunken image. */
    private final int width;

    @Override
    public String calculateHash(byte[] imageData) {
        if (imageData == null || imageData.length == 0) {
            log.warn("Cannot calculate {} hash for null or empty image data", name);
            return null;
        }

        try (ByteArrayInputStream bis = new ByteArrayInputStream(imageData)) {
            BufferedImage image = ImageIO.read(bis);
            if (image == null) {
                log.warn("ImageIO could not decode image for {} hashing", name);
                return null;
            }
            return HexFormat.of().toHexDigits(hashBits(shrinkToGrayscale(image)));
        } catch (IOException e) {
            log.error("Failed to calculate {} hash: {}", name, e.getMessage(), e);
            return null;
        }
    }

    /**
     * The hash of the shrunken grayscale image, which is {@link #HASH_SIZE} rows high.
     */
    protected abstract long hashBits(BufferedImage grayscale);

    private BufferedImage shrinkToGrayscale(BufferedImage original) {
        BufferedImage grayscale = new BufferedImage(width, HASH_SIZE, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = grayscale.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(original, 0, 0, width, HASH_SIZE, null);
        g.dispose();
        return grayscale;
    }
}
