package org.stapledon.api.controller;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.stapledon.common.dto.ImageDto;
import org.stapledon.common.dto.PromotionManifest;
import org.stapledon.engine.promotion.DevInstance;
import org.stapledon.engine.promotion.PromotionSourceService;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Optional;

import com.google.gson.Gson;
import lombok.extern.slf4j.Slf4j;

/**
 * Serves this instance's strips to another instance's PromoteFromDevJob (dev to prod): a manifest of the strips on disk for a date range, then
 * each strip. Machine-to-machine, so REST with a shared token ({@code PromotionTokenFilter}) rather than GraphQL. Unlike
 * {@link ComicController}, it serves disabled comics too and doesn't count toward access metrics.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/promotion")
public class PromotionController {

    private final PromotionSourceService promotionSourceService;
    private final Gson gson;

    public PromotionController(PromotionSourceService promotionSourceService, @Qualifier("gsonWithLocalDate") Gson gson) {
        this.promotionSourceService = promotionSourceService;
        this.gson = gson;
    }

    /**
     * The comics with strips between {@code from} and {@code to} (inclusive, at most {@code comics.promotion.max-days} days), optionally only
     * one source or one comic. Written with Gson, which the reading instance parses it with.
     */
    @GetMapping("/manifest")
    public ResponseEntity<String> manifest(
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "source", required = false) String source,
            @RequestParam(name = "sourceIdentifier", required = false) String sourceIdentifier) {
        try {
            PromotionManifest manifest = promotionSourceService.manifest(from, to, source, sourceIdentifier);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(gson.toJson(manifest));
        } catch (IllegalArgumentException e) {
            log.warn("Promotion manifest refused: {}", e.getMessage());
            return ResponseEntity.badRequest()
                    .contentType(MediaType.TEXT_PLAIN)
                    .body(e.getMessage());
        }
    }

    /**
     * The comics whose full archive is fetched here, with every strip of the complete ones.
     */
    @GetMapping("/archives")
    public ResponseEntity<String> archives() {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(gson.toJson(promotionSourceService.archives()));
    }

    /**
     * One strip's image, with its transcript and alt text (URL-encoded) in {@code X-Transcript} and {@code X-Alt-Text} when it has them, and the
     * number of its images in {@code X-Image-Count} when it has several. 404 when there's no such comic or strip.
     */
    @GetMapping("/strips/{source}/{sourceIdentifier}/{date}")
    public ResponseEntity<byte[]> strip(
            @PathVariable("source") String source,
            @PathVariable("sourceIdentifier") String sourceIdentifier,
            @PathVariable("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return respond(promotionSourceService.strip(source, sourceIdentifier, date));
    }

    /**
     * One of a strip's images after the first, by its number counted from 1, with its alt text in {@code X-Alt-Text} when it has one.
     */
    @GetMapping("/strips/{source}/{sourceIdentifier}/{date}/{number}")
    public ResponseEntity<byte[]> extraImage(
            @PathVariable("source") String source,
            @PathVariable("sourceIdentifier") String sourceIdentifier,
            @PathVariable("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @PathVariable("number") int number) {
        return respond(promotionSourceService.extraImage(source, sourceIdentifier, date, number));
    }

    private static ResponseEntity<byte[]> respond(Optional<ImageDto> found) {
        return found.map(image -> {
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(image.getMimeType()));
            addTextHeader(builder, DevInstance.TRANSCRIPT_HEADER, image.getTranscript());
            addTextHeader(builder, DevInstance.ALT_TEXT_HEADER, image.getAltText());
            if (!image.getExtraImages().isEmpty()) {
                builder.header(DevInstance.IMAGE_COUNT_HEADER, String.valueOf(image.getExtraImages().size() + 1));
            }
            return builder.body(Base64.getDecoder().decode(image.getImageData()));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static void addTextHeader(ResponseEntity.BodyBuilder builder, String name, String value) {
        if (value != null && !value.isBlank()) {
            builder.header(name, URLEncoder.encode(value, StandardCharsets.UTF_8));
        }
    }
}
