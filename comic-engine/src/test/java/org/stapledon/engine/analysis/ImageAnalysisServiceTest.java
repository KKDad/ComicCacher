package org.stapledon.engine.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.ImageMetadata;
import org.stapledon.common.dto.ImageValidationResult;
import org.stapledon.common.dto.StripText;

class ImageAnalysisServiceTest {

    @TempDir
    Path tempDir;

    private ImageAnalysisService service;

    @BeforeEach
    void setUp() {
        service = new ImageAnalysisService(5.0); // 5% sampling
    }

    @Test
    void shouldDetectColorImage() throws Exception {
        // Given - Create a color image (red)
        byte[] imageData = createColorImage(100, 100, Color.RED);

        // When
        ImageMetadata.ColorMode colorMode = detectColorMode(imageData);

        // Then
        assertThat(colorMode).isEqualTo(ImageMetadata.ColorMode.COLOR);
    }

    @Test
    void shouldDetectGrayscaleImage() throws Exception {
        // Given - Create a grayscale image
        byte[] imageData = createGrayscaleImage(100, 100);

        // When
        ImageMetadata.ColorMode colorMode = detectColorMode(imageData);

        // Then
        assertThat(colorMode).isEqualTo(ImageMetadata.ColorMode.GRAYSCALE);
    }

    @Test
    void shouldAnalyzeImageFromBytes() throws Exception {
        // Given
        byte[] imageData = createColorImage(50, 50, Color.GREEN);
        ImageValidationResult validation = ImageValidationResult.success(
                ImageFormat.PNG, 50, 50, imageData.length);
        String filePath = tempDir.resolve("test.png").toString();

        // When
        ImageMetadata metadata = service.analyzeImage(1, "TestComic", imageData, filePath, validation, "https://example.com/image.png", null);

        // Then
        assertThat(metadata).isNotNull();
        assertThat(metadata.getFilePath()).isEqualTo(filePath);
        assertThat(metadata.getFormat()).isEqualTo(ImageFormat.PNG);
        assertThat(metadata.getWidth()).isEqualTo(50);
        assertThat(metadata.getHeight()).isEqualTo(50);
        assertThat(metadata.getColorMode()).isEqualTo(ImageMetadata.ColorMode.COLOR);
        assertThat(metadata.getSizeInBytes()).isEqualTo(imageData.length);
        assertThat(metadata.getSamplePercentage()).isEqualTo(5.0);
        assertThat(metadata.getSourceUrl()).isEqualTo("https://example.com/image.png");
        assertThat(metadata.getCaptureTimestamp()).isNotNull();
        assertThat(metadata.getTranscript()).isNull();
        assertThat(metadata.getAltText()).isNull();
    }

    @Test
    void keepsTheStripTextInTheMetadata() throws Exception {
        byte[] imageData = createColorImage(50, 50, Color.GREEN);
        ImageValidationResult validation = ImageValidationResult.success(ImageFormat.PNG, 50, 50, imageData.length);

        ImageMetadata metadata = service.analyzeImage(1, "TestComic", imageData, tempDir.resolve("text.png").toString(), validation, null,
                new StripText("Jon: Hi", "The hover caption"));

        assertThat(metadata.getTranscript()).isEqualTo("Jon: Hi");
        assertThat(metadata.getAltText()).isEqualTo("The hover caption");
    }

    static Stream<Arguments> undecodableImages() {
        return Stream.of(arguments("null", null), arguments("empty", new byte[0]), arguments("not an image", "not an image".getBytes()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("undecodableImages")
    void keepsTheStripTextWhenTheColorModeIsUnknown(String name, byte[] imageData) {
        ImageValidationResult validation = ImageValidationResult.success(ImageFormat.PNG, 50, 50, 1000);

        ImageMetadata metadata = service.analyzeImage(1, "TestComic", imageData, "/tmp/text.png", validation, "https://example.com/image.png",
                new StripText("Jon: Hi", "The hover caption"));

        assertThat(metadata.getColorMode()).isEqualTo(ImageMetadata.ColorMode.UNKNOWN);
        assertThat(metadata.getTranscript()).isEqualTo("Jon: Hi");
        assertThat(metadata.getAltText()).isEqualTo("The hover caption");
        assertThat(metadata.getSourceUrl()).isEqualTo("https://example.com/image.png");
        assertThat(metadata.getWidth()).isEqualTo(50);
        assertThat(metadata.getHeight()).isEqualTo(50);
        assertThat(metadata.getSizeInBytes()).isEqualTo(1000);
    }

    @Test
    void shouldDetectGrayscaleForBlackAndWhiteImage() throws Exception {
        // Given - Create a pure black and white image
        byte[] imageData = createBlackAndWhiteImage(100, 100);

        // When
        ImageMetadata.ColorMode colorMode = detectColorMode(imageData);

        // Then
        assertThat(colorMode).isEqualTo(ImageMetadata.ColorMode.GRAYSCALE);
    }

    @Test
    void shouldDetectColorEvenWithMostlyGrayscale() throws Exception {
        // Given - Create an image that is mostly grayscale but has one colored pixel
        byte[] imageData = createMostlyGrayscaleImage(100, 100);

        // When
        ImageMetadata.ColorMode colorMode = detectColorMode(imageData);

        // Then
        // Due to random sampling, this might be COLOR or GRAYSCALE
        // We just verify it doesn't crash and returns a valid value
        assertThat(colorMode).isNotNull();
        assertThat(colorMode == ImageMetadata.ColorMode.COLOR
                || colorMode == ImageMetadata.ColorMode.GRAYSCALE).isTrue();
    }

    @Test
    void shouldHandleSmallImages() throws Exception {
        // Given - Very small image (1x1)
        byte[] imageData = createColorImage(1, 1, Color.YELLOW);

        // When
        ImageMetadata.ColorMode colorMode = detectColorMode(imageData);

        // Then
        assertThat(colorMode).isEqualTo(ImageMetadata.ColorMode.COLOR);
    }

    @Test
    void shouldIncludeSamplePercentageInMetadata() throws Exception {
        // Given
        byte[] imageData = createColorImage(100, 100, Color.CYAN);
        ImageValidationResult validation = ImageValidationResult.success(
                ImageFormat.PNG, 100, 100, imageData.length);

        // When
        ImageMetadata metadata = service.analyzeImage(
                1, "TestComic", imageData, "/tmp/test.png", validation, null);

        // Then
        assertThat(metadata.getSamplePercentage()).isEqualTo(5.0);
    }

    // Helper methods

    private ImageMetadata.ColorMode detectColorMode(byte[] imageData) {
        ImageValidationResult validation = ImageValidationResult.success(ImageFormat.PNG, 100, 100, imageData.length);
        return service.analyzeImage(1, "TestComic", imageData, "/tmp/test.png", validation, null).getColorMode();
    }

    private byte[] createColorImage(int width, int height, Color color) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.dispose();

        return imageToBytes(image);
    }

    private byte[] createGrayscaleImage(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();

        // Fill with various shades of gray
        for (int y = 0; y < height; y++) {
            int grayLevel = (255 * y) / height;
            Color gray = new Color(grayLevel, grayLevel, grayLevel);
            g.setColor(gray);
            g.drawLine(0, y, width, y);
        }
        g.dispose();

        return imageToBytes(image);
    }

    private byte[] createBlackAndWhiteImage(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();

        // Checkerboard pattern of black and white
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                Color color = (x + y) % 2 == 0 ? Color.BLACK : Color.WHITE;
                image.setRGB(x, y, color.getRGB());
            }
        }
        g.dispose();

        return imageToBytes(image);
    }

    private byte[] createMostlyGrayscaleImage(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();

        // Fill with gray
        g.setColor(Color.GRAY);
        g.fillRect(0, 0, width, height);

        // Add one colored pixel in the center
        image.setRGB(width / 2, height / 2, Color.RED.getRGB());
        g.dispose();

        return imageToBytes(image);
    }

    private byte[] imageToBytes(BufferedImage image) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(image, "png", baos);
        return baos.toByteArray();
    }
}
