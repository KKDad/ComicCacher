package org.stapledon;

import org.stapledon.engine.promotion.DevInstance;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import com.sun.net.httpserver.HttpServer;

/**
 * Stand-in for the dev API that promotion pulls from. It is started once and left running, because the shared context holds its URL.
 */
public final class StubDevServer {

    private static final HttpServer DEV;
    private static volatile byte[] image = new byte[0];
    private static volatile int imageCount = 1;
    private static volatile String archives = "{}";
    private static volatile String manifest = "{}";

    static {
        try {
            DEV = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        DEV.createContext("/api/v1/promotion/manifest", exchange -> {
            byte[] body = manifest.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        DEV.createContext("/api/v1/promotion/archives", exchange -> {
            byte[] body = archives.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        DEV.createContext("/api/v1/promotion/strips/", exchange -> {
            exchange.getResponseHeaders().add(DevInstance.IMAGE_COUNT_HEADER, String.valueOf(imageCount));
            exchange.getResponseHeaders().add(DevInstance.TRANSCRIPT_HEADER, "Promoted%20from%20dev");
            exchange.sendResponseHeaders(200, image.length);
            exchange.getResponseBody().write(image);
            exchange.close();
        });
        DEV.start();
    }

    private StubDevServer() {
    }

    public static String url() {
        return "http://127.0.0.1:" + DEV.getAddress().getPort();
    }

    public static void serve(String newManifest, byte[] newImage) {
        manifest = newManifest;
        image = newImage;
        imageCount = 1;
    }

    /**
     * Serves full archives whose strips each consist of {@code newImageCount} times the same image.
     */
    public static void serveArchives(String newArchives, byte[] newImage, int newImageCount) {
        archives = newArchives;
        image = newImage;
        imageCount = newImageCount;
    }
}
