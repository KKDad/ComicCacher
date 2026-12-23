package org.stapledon.api.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;
import org.stapledon.common.model.ComicImageNotFoundException;
import org.stapledon.engine.management.ComicAvatarService;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.management.StripQueryService;
import org.stapledon.metrics.collector.AccessMetricsCollector;

import java.time.LocalDate;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;

/**
 * REST Controller for binary image endpoints.
 *
 * Serves avatars and strip images, which the GraphQL API (ComicResolver) refers to
 * by URL rather than carrying them as base64.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping({ "/api/v1" })
public class ComicController {

    private final ComicRecordService comicRecords;
    private final StripQueryService stripQueries;
    private final ComicAvatarService comicAvatars;
    private final AccessMetricsCollector accessMetricsCollector;

    /**
     * Retrieve the avatar image for a comic.
     */
    @GetMapping("/comics/{comic}/avatar")
    public @ResponseBody ResponseEntity<byte[]> retrieveAvatar(@PathVariable(name = "comic") Integer comicId) {
        long start = System.nanoTime();
        return comicAvatars.getAvatar(comicId)
                .map(imageDto -> {
                    byte[] imageBytes = Base64.getDecoder().decode(imageDto.getImageData());
                    trackAccess(comicId, true, (System.nanoTime() - start) / 1_000_000);
                    return ResponseEntity.ok()
                            .contentType(MediaType.parseMediaType(imageDto.getMimeType()))
                            .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS))
                            .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(imageBytes.length))
                            .body(imageBytes);
                })
                .orElseThrow(() -> ComicImageNotFoundException.forAvatar(comicId));
    }

    /**
     * Retrieve the comic strip image for a specific date. A hidden comic's strips are not served: images are fetched without credentials, so this
     * endpoint can't tell an admin from a reader.
     */
    @GetMapping("/comics/{comic}/strip/{date}")
    public @ResponseBody ResponseEntity<byte[]> retrieveStrip(
            @PathVariable(name = "comic") Integer comicId,
            @PathVariable(name = "date") LocalDate date) {
        return retrieveStripImage(comicId, date, 1);
    }

    /**
     * Retrieve one image of a strip that has several, by its number, counted from 1.
     */
    @GetMapping("/comics/{comic}/strip/{date}/{number}")
    public @ResponseBody ResponseEntity<byte[]> retrieveStripImage(
            @PathVariable(name = "comic") Integer comicId,
            @PathVariable(name = "date") LocalDate date,
            @PathVariable(name = "number") int number) {
        long start = System.nanoTime();
        boolean hidden = comicRecords.getComic(comicId).map(comic -> !comic.isEnabled()).orElse(false);
        if (hidden) {
            throw new ComicImageNotFoundException(comicId, date);
        }
        return stripQueries.getStripImage(comicId, date, number)
                .map(imageDto -> {
                    byte[] imageBytes = Base64.getDecoder().decode(imageDto.getImageData());
                    trackAccess(comicId, true, (System.nanoTime() - start) / 1_000_000);
                    return ResponseEntity.ok()
                            .contentType(MediaType.parseMediaType(imageDto.getMimeType()))
                            .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS))
                            .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(imageBytes.length))
                            .body(imageBytes);
                })
                .orElseThrow(() -> new ComicImageNotFoundException(comicId, date));
    }

    /**
     * Track access metrics for a comic retrieval.
     */
    private void trackAccess(int comicId, boolean isHit, long accessTimeMs) {
        comicRecords.getComic(comicId)
                .ifPresent(comic -> accessMetricsCollector.trackAccess(comic.getName(), isHit, accessTimeMs));
    }
}