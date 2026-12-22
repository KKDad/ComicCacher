package org.stapledon.engine.validation.hasher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

import org.stapledon.common.service.ImageHasher;

/**
 * Pins what each hasher returns. The hashes are stored in the per-year hash files, so a changed value would stop old strips from matching.
 */
class StoredHashValuesTest {

    static Stream<Arguments> hashes() throws IOException {
        byte[] colour = blocks(BufferedImage.TYPE_INT_RGB, 1, false);
        byte[] gray = blocks(BufferedImage.TYPE_BYTE_GRAY, 2, false);
        byte[] transparent = blocks(BufferedImage.TYPE_INT_ARGB, 3, false);
        byte[] fading = blocks(BufferedImage.TYPE_INT_RGB, 0, true);
        return Stream.of(
                arguments("dHash of colour blocks", new DifferenceImageHasher(), colour, "d4dd9e566b3bcb0c"),
                arguments("dHash of gray blocks", new DifferenceImageHasher(), gray, "975390da948edc65"),
                arguments("dHash of an image with alpha", new DifferenceImageHasher(), transparent, "a454c82a94caa9ea"),
                arguments("dHash with every bit set", new DifferenceImageHasher(), fading, "ffffffffffffffff"),
                arguments("aHash of colour blocks", new AverageImageHasher(), colour, "242d0e07b9df79c6"),
                arguments("aHash of gray blocks", new AverageImageHasher(), gray, "4303ec6ff4460734"),
                arguments("aHash of an image with alpha", new AverageImageHasher(), transparent, "54a62e8ef632c832"),
                arguments("aHash starting with a zero", new AverageImageHasher(), fading, "0f0f0f0f0f0f0f0f"),
                arguments("MD5", new MD5ImageHasher(), text("comic"), "1d51cd4fc605dd5324f91ea1bafb05bb"),
                arguments("MD5 starting with zeros", new MD5ImageHasher(), text("strip-98"), "000ca48066f11e6f2c3bf5e526c4258e"),
                arguments("SHA-256", new SHA256ImageHasher(), text("comic"), "7e002e1ba02e628e7422bd3017520effa8cc1638662efa78a78b6af1548eb575"),
                arguments("SHA-256 starting with zeros", new SHA256ImageHasher(), text("strip-591"), "00a91ab39d506125eec0cb24940075dd9b21ec6b0abcebfe40d0590b58ecb93c"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("hashes")
    void returnsTheStoredValue(String name, ImageHasher hasher, byte[] image, String expected) {
        assertThat(hasher.calculateHash(image)).isEqualTo(expected);
    }

    private static byte[] text(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * A 360x160 PNG of 40x20 blocks: seeded random colours, or gray fading out to the right.
     */
    private static byte[] blocks(int imageType, long seed, boolean fading) throws IOException {
        Random random = new Random(seed);
        BufferedImage image = new BufferedImage(360, 160, imageType);
        for (int y = 0; y < 160; y += 20) {
            for (int x = 0; x < 360; x += 40) {
                int gray = 240 - x / 2;
                int rgb = fading ? 0xFF000000 | gray << 16 | gray << 8 | gray : 0xFF000000 | random.nextInt(0x1000000);
                for (int i = 0; i < 40 * 20; i++) {
                    image.setRGB(x + i % 40, y + i / 40, rgb);
                }
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
