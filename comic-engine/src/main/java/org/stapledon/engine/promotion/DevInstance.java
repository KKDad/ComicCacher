package org.stapledon.engine.promotion;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.PromotionArchives;
import org.stapledon.common.dto.PromotionManifest;
import org.stapledon.common.dto.StripImageData;
import org.stapledon.common.dto.StripText;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

/**
 * The other instance (dev, at {@code comics.promotion.source-url}) that this one copies strips from, over its promotion endpoints.
 */
@Component
public class DevInstance {

    public static final String ALT_TEXT_HEADER = "X-Alt-Text";
    public static final String IMAGE_COUNT_HEADER = "X-Image-Count";
    public static final String TOKEN_HEADER = "X-Promotion-Token";
    public static final String TRANSCRIPT_HEADER = "X-Transcript";

    private static final String BASE_PATH = "/api/v1/promotion/";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final Gson gson;
    private final HttpClient http;
    private final String sourceUrl;
    private final String token;

    @Autowired
    public DevInstance(@Qualifier("gsonWithLocalDate") Gson gson, @Value("${comics.promotion.source-url:}") String sourceUrl,
            @Value("${comics.promotion.token:}") String token) {
        this(gson, HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(TIMEOUT).build(), sourceUrl, token);
    }

    DevInstance(Gson gson, HttpClient http, String sourceUrl, String token) {
        this.gson = gson;
        this.http = http;
        this.sourceUrl = sourceUrl.strip().replaceAll("/+$", "");
        this.token = token.strip();
    }

    /**
     * Thrown when the other instance can't be reached or refuses the request, so nothing can be promoted.
     */
    public static class PromotionException extends RuntimeException {

        public PromotionException(String message) {
            super(message);
        }
    }

    /**
     * True when both the other instance's URL and the shared token are set, so this instance copies from it.
     */
    public boolean isConfigured() {
        return !sourceUrl.isEmpty() && !token.isEmpty();
    }

    /**
     * The other instance's URL.
     */
    String url() {
        return sourceUrl;
    }

    /**
     * The strips it has between two dates, optionally only one source's or one comic's. Throws {@link PromotionException} when it can't be read.
     */
    PromotionManifest manifest(LocalDate from, LocalDate to, String source, String sourceIdentifier) {
        StringBuilder path = new StringBuilder("manifest?from=").append(from).append("&to=").append(to);
        if (source != null) {
            path.append("&source=").append(URLEncoder.encode(source, StandardCharsets.UTF_8));
        }
        if (sourceIdentifier != null) {
            path.append("&sourceIdentifier=").append(URLEncoder.encode(sourceIdentifier, StandardCharsets.UTF_8));
        }
        return read(path.toString(), "promotion manifest", PromotionManifest.class)
                .orElseThrow(() -> new PromotionException(sourceUrl + " returned HTTP 404 for the promotion manifest"));
    }

    /**
     * The full archives it fetches; empty when its version doesn't serve them yet. Throws {@link PromotionException} when they can't be read.
     */
    Optional<PromotionArchives> archives() {
        return read("archives", "list of full archives", PromotionArchives.class);
    }

    /**
     * One strip, with all its images; empty when it doesn't have it. Throws IOException when it doesn't answer as it should.
     */
    Optional<ComicSaveData> strip(Comic comic, LocalDate date) throws IOException {
        String path = "strips/" + pathSegment(comic.getSource()) + "/" + pathSegment(comic.getSourceIdentifier()) + "/" + date;
        Optional<HttpResponse<byte[]>> first = image(path);
        if (first.isEmpty()) {
            return Optional.empty();
        }
        int images = first.get().headers().firstValue(IMAGE_COUNT_HEADER).map(Integer::parseInt).orElse(1);
        List<StripImageData> extraImages = new ArrayList<>();
        for (int number = 2; number <= images; number++) {
            Optional<HttpResponse<byte[]>> extra = image(path + "/" + number);
            if (extra.isEmpty()) {
                return Optional.empty();
            }
            extraImages.add(new StripImageData(extra.get().body(), header(extra.get(), ALT_TEXT_HEADER)));
        }
        StripText text = new StripText(header(first.get(), TRANSCRIPT_HEADER), header(first.get(), ALT_TEXT_HEADER));
        return Optional.of(ComicSaveData.builder().imageData(first.get().body()).text(text).extraImages(extraImages).build());
    }

    private Optional<HttpResponse<byte[]>> image(String path) throws IOException {
        HttpResponse<byte[]> response = send(path, HttpResponse.BodyHandlers.ofByteArray());
        return switch (response.statusCode()) {
            case 200 -> Optional.of(response);
            case 404 -> Optional.empty();
            default -> throw new IOException(sourceUrl + " returned HTTP " + response.statusCode());
        };
    }

    /**
     * Reads a JSON answer; empty on a 404.
     */
    private <T> Optional<T> read(String path, String what, Class<T> type) {
        HttpResponse<String> response;
        try {
            response = send(path, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new PromotionException("Can't read the " + what + " from " + sourceUrl + ": " + e);
        }
        int status = response.statusCode();
        if (status == 401 || status == 403) {
            throw new PromotionException(sourceUrl + " rejected the promotion token (HTTP " + status + "); check comics.promotion.token on both instances");
        }
        if (status == 404) {
            return Optional.empty();
        }
        if (status != 200) {
            throw new PromotionException(sourceUrl + " returned HTTP " + status + " for the " + what);
        }
        try {
            return Optional.of(Optional.ofNullable(gson.fromJson(response.body(), type))
                    .orElseThrow(() -> new PromotionException(sourceUrl + " returned an empty " + what)));
        } catch (JsonParseException e) {
            throw new PromotionException(sourceUrl + " returned a " + what + " that can't be read: " + e.getMessage());
        }
    }

    private <T> HttpResponse<T> send(String path, HttpResponse.BodyHandler<T> body) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(sourceUrl + BASE_PATH + path))
                .timeout(TIMEOUT)
                .header(TOKEN_HEADER, token)
                .GET()
                .build();
        try {
            return http.send(request, body);
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            throw new PromotionException("Interrupted while reading from " + sourceUrl);
        }
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name)
                .map(value -> URLDecoder.decode(value, StandardCharsets.UTF_8))
                .orElse(null);
    }

    private static String pathSegment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
