package org.stapledon.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.stapledon.AbstractIntegrationTest;
import org.stapledon.StubDevServer;
import org.stapledon.batch.TestImageGenerator;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.dto.ImageFormat;
import org.stapledon.common.dto.PromotionArchives;
import org.stapledon.common.dto.PromotionArchives.ArchiveManifest;
import org.stapledon.common.dto.PromotionManifest;
import org.stapledon.common.service.RetrievalStatusService;
import org.stapledon.engine.batch.ArchiveBackfillService;
import org.stapledon.engine.batch.ArchiveBackfillService.ArchiveProgress;
import org.stapledon.engine.batch.ArchiveBackfillService.ArchiveStatus;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.promotion.ArchivePromotionService;
import org.stapledon.engine.promotion.ArchivePromotionService.ArchivePromotionResult;
import org.stapledon.engine.promotion.DevInstance;
import org.stapledon.engine.promotion.DevPromotionService;
import org.stapledon.engine.promotion.DevPromotionService.PromotionResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import com.google.gson.Gson;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;

/**
 * Promotion end to end. The serving side: the endpoints answer only a request carrying the shared token, and list and hand out the strips on
 * disk. The receiving side: PromoteFromDevJob's service, pointed at a stand-in for dev, writes a strip with its sidecar, date index and image
 * hashes and a successful retrieval record, and a second run changes nothing.
 */
class PromotionIT extends AbstractIntegrationTest {

    static final String TOKEN = "integration-promotion-token";

    private static final String BASE = "/api/v1/promotion";
    private static final LocalDate SERVED_DATE = LocalDate.of(2024, 5, 19);

    @Autowired
    private ArchiveBackfillService archives;

    @Autowired
    private ArchivePromotionService archivePromotion;

    @Autowired
    private DevPromotionService promotionService;

    @Autowired
    private ComicRecordService comicRecords;

    @Autowired
    private RetrievalStatusService retrievalStatusService;

    @Autowired
    private Clock clock;

    @Autowired
    @Qualifier("gsonWithLocalDate")
    private Gson gson;

    @BeforeAll
    static void createServedStrip() throws IOException {
        Path yearDir = Paths.get("./integration-cache", "TestComic", "2024");
        Files.createDirectories(yearDir);
        TestImageGenerator.createTestImage(yearDir.resolve(SERVED_DATE + ".png").toFile(), 200, 100, ImageFormat.PNG);
    }

    @Test
    void endpointsNeedTheSharedToken() throws Exception {
        String manifest = BASE + "/manifest?from=" + SERVED_DATE + "&to=" + SERVED_DATE;
        mockMvc.perform(get(manifest)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(manifest).header(DevInstance.TOKEN_HEADER, "wrong")).andExpect(status().isUnauthorized());

        String adminJwt = givens.givenAdministrator().authenticate();
        mockMvc.perform(get(manifest).header(HttpHeaders.AUTHORIZATION, "Bearer " + adminJwt)).andExpect(status().isForbidden());

        mockMvc.perform(get(manifest).header(DevInstance.TOKEN_HEADER, TOKEN)).andExpect(status().isOk());
    }

    @Test
    void aRefusalKeepsItsStatusWhenForwardedToTheErrorPage() throws Exception {
        mockMvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 403).with(request -> {
            request.setDispatcherType(DispatcherType.ERROR);
            return request;
        })).andExpect(status().isForbidden());

        // Asked for directly, it needs a session like any other page
        mockMvc.perform(get("/error")).andExpect(status().isUnauthorized());
    }

    @Test
    void servesTheManifestAndStrips() throws Exception {
        String body = mockMvc.perform(get(BASE + "/manifest?from=" + SERVED_DATE.minusDays(6) + "&to=" + SERVED_DATE)
                        .header(DevInstance.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        PromotionManifest manifest = gson.fromJson(body, PromotionManifest.class);
        assertThat(manifest.comics()).contains(new PromotionManifest.ComicManifest("gocomics", "testcomic", "Test Comic", List.of(SERVED_DATE)));

        byte[] strip = mockMvc.perform(get(BASE + "/strips/gocomics/testcomic/" + SERVED_DATE).header(DevInstance.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(strip).isEqualTo(Files.readAllBytes(Paths.get("./integration-cache", "TestComic", "2024", SERVED_DATE + ".png")));

        mockMvc.perform(get(BASE + "/strips/gocomics/nobody/" + SERVED_DATE).header(DevInstance.TOKEN_HEADER, TOKEN))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(BASE + "/manifest?from=" + SERVED_DATE.minusDays(30) + "&to=" + SERVED_DATE).header(DevInstance.TOKEN_HEADER, TOKEN))
                .andExpect(status().isBadRequest());
    }

    @Test
    void copiesACompleteArchiveWithEveryImageAndItsStripNumbers() throws Exception {
        int id = comicRecords.createComic(Comic.builder().name("Copied Archive").source("xkcd").sourceIdentifier("copied-archive").build()).orElseThrow().getId();
        try {
            LocalDate date = LocalDate.of(2024, 3, 4);
            Path image = Files.createTempFile("archived", ".png");
            TestImageGenerator.createTestImage(image.toFile(), 310, 130, ImageFormat.PNG);
            byte[] devImage = Files.readAllBytes(image);
            Files.delete(image);
            StubDevServer.serveArchives(gson.toJson(new PromotionArchives(List.of(
                    new ArchiveManifest("xkcd", "copied-archive", "Copied Archive", true, "5", "5", List.of(date), List.of(5))))), devImage, 3);

            assertThat(archivePromotion.promote("xkcd", id)).isEqualTo(new ArchivePromotionResult(1, 0));

            Path comicDir = Paths.get("./integration-cache", "CopiedArchive");
            assertThat(comicDir.resolve("2024").resolve(date + ".png")).hasBinaryContent(devImage);
            assertThat(comicDir.resolve("2024").resolve(date.toString()).resolve("03.png")).hasBinaryContent(devImage);
            Comic copied = comicRecords.getComic(id).orElseThrow();
            assertThat(copied.getFirstStripNumber()).isEqualTo(5);
            assertThat(copied.getNewest()).isEqualTo(date);
            assertThat(archives.progress(copied)).get().extracting(ArchiveProgress::status, ArchiveProgress::stripsLeft).containsExactly(ArchiveStatus.COMPLETE, 0);

            // And what was copied can be served on
            mockMvc.perform(get(BASE + "/strips/xkcd/copied-archive/" + date).header(DevInstance.TOKEN_HEADER, TOKEN))
                    .andExpect(status().isOk()).andExpect(header().string(DevInstance.IMAGE_COUNT_HEADER, "3"));
            mockMvc.perform(get(BASE + "/strips/xkcd/copied-archive/" + date + "/3").header(DevInstance.TOKEN_HEADER, TOKEN)).andExpect(status().isOk());
            mockMvc.perform(get(BASE + "/strips/xkcd/copied-archive/" + date + "/4").header(DevInstance.TOKEN_HEADER, TOKEN)).andExpect(status().isNotFound());
            mockMvc.perform(get(BASE + "/archives").header(DevInstance.TOKEN_HEADER, TOKEN))
                    .andExpect(status().isOk()).andExpect(content().string(containsString("\"copied-archive\"")));
            mockMvc.perform(get(BASE + "/archives")).andExpect(status().isUnauthorized());
        } finally {
            comicRecords.deleteComic(id);
        }
    }

    @Test
    void promotesAMissingStripWithItsMetadata_once() throws Exception {
        LocalDate today = LocalDate.now(clock);
        Path image = Files.createTempFile("promoted", ".png");
        TestImageGenerator.createTestImage(image.toFile(), 300, 120, ImageFormat.PNG);
        byte[] devImage = Files.readAllBytes(image);
        Files.delete(image);
        String devManifest = gson.toJson(new PromotionManifest(today, today,
                List.of(new PromotionManifest.ComicManifest("comicskingdom", "anothertestcomic", "Another Test Comic", List.of(today)))));
        StubDevServer.serve(devManifest, devImage);

        PromotionResult first = promotionService.promote(1, "comicskingdom", null);

        assertThat(first.promoted()).isEqualTo(1);
        Path comicDir = Paths.get("./integration-cache", "AnotherTestComic");
        Path yearDir = comicDir.resolve(String.valueOf(today.getYear()));
        assertThat(yearDir.resolve(today + ".png")).hasBinaryContent(devImage);
        assertThat(yearDir.resolve(today + ".json")).content().contains("Promoted from dev");
        assertThat(yearDir.resolve("image-hashes.json")).exists();
        assertThat(comicDir.resolve("available-dates.json")).content().contains(today.toString());
        assertThat(comicRecords.getComic(2)).get().extracting(comic -> comic.getNewest()).isEqualTo(today);
        assertThat(retrievalStatusService.getRetrievalRecord("2_" + today)).get()
                .extracting(record -> record.getStatus())
                .isEqualTo(ComicRetrievalStatus.SUCCESS);

        PromotionResult second = promotionService.promote(1, "comicskingdom", null);

        assertThat(second.promoted()).isZero();
        assertThat(second.alreadyHere()).isEqualTo(1);
    }
}
