package org.stapledon.engine.downloader;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Joins the pieces of a strip that a source serves as several images, one above the next, since a strip is stored as one image.
 */
final class VerticalImageStack {

    private VerticalImageStack() {
    }

    /**
     * A single image comes back as it is. Several become one PNG as wide as the widest, each piece centred on white.
     *
     * @throws IOException if a piece can't be decoded
     */
    static byte[] of(List<byte[]> pieces) throws IOException {
        if (pieces.size() == 1) {
            return pieces.getFirst();
        }

        List<BufferedImage> images = new ArrayList<>(pieces.size());
        for (byte[] piece : pieces) {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(piece));
            if (image == null) {
                throw new IOException("Unreadable piece " + (images.size() + 1) + " of a " + pieces.size() + "-image strip");
            }
            images.add(image);
        }

        int width = images.stream().mapToInt(BufferedImage::getWidth).max().orElseThrow();
        int height = images.stream().mapToInt(BufferedImage::getHeight).sum();
        BufferedImage stacked = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = stacked.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            int top = 0;
            for (BufferedImage image : images) {
                graphics.drawImage(image, (width - image.getWidth()) / 2, top, null);
                top += image.getHeight();
            }
        } finally {
            graphics.dispose();
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(stacked, "png", out);
        return out.toByteArray();
    }
}
