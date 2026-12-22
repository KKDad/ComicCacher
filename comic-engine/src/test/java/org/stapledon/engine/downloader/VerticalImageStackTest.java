package org.stapledon.engine.downloader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;

class VerticalImageStackTest {

    @Test
    void leavesASingleImageAsItIs() throws IOException {
        byte[] only = {1, 2, 3};

        assertThat(VerticalImageStack.of(List.of(only))).isSameAs(only);
    }

    @Test
    void stacksPiecesInOrderCentringTheNarrowerOnes() throws IOException {
        byte[] stacked = VerticalImageStack.of(List.of(png(10, 4, Color.RED), png(6, 2, Color.BLUE)));

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(stacked));
        assertThat(image.getWidth()).isEqualTo(10);
        assertThat(image.getHeight()).isEqualTo(6);
        assertThat(new Color(image.getRGB(0, 0))).isEqualTo(Color.RED);
        assertThat(new Color(image.getRGB(0, 4))).isEqualTo(Color.WHITE);
        assertThat(new Color(image.getRGB(2, 4))).isEqualTo(Color.BLUE);
        assertThat(new Color(image.getRGB(9, 5))).isEqualTo(Color.WHITE);
    }

    @Test
    void refusesAPieceItCannotRead() throws IOException {
        byte[] good = png(4, 4, Color.RED);

        assertThatThrownBy(() -> VerticalImageStack.of(List.of(good, new byte[] {1, 2, 3}))).isInstanceOf(IOException.class).hasMessageContaining("piece 2");
    }

    static byte[] png(int width, int height, Color color) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
