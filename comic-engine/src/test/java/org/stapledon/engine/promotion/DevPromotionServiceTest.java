package org.stapledon.engine.promotion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicIdentifier;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.dto.ComicSaveData;
import org.stapledon.common.dto.PromotionManifest;
import org.stapledon.common.dto.SaveResult;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.service.ComicStorageFacade;
import org.stapledon.common.service.RetrievalStatusService;
import org.stapledon.common.util.GsonUtils;
import org.stapledon.engine.downloader.DownloaderFacade;
import org.stapledon.engine.management.ComicRecordService;
import org.stapledon.engine.promotion.DevInstance.PromotionException;
import org.stapledon.engine.promotion.DevPromotionService.PromotionResult;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

class DevPromotionServiceTest {

    private static final String TOKEN = "s3cret";
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 1);
    private static final LocalDate YESTERDAY = TODAY.minusDays(1);
    private static final byte[] IMAGE = {1, 2, 3};

    private final Gson gson = GsonUtils.createGsonBuilder().create();
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-01T14:00:00Z"), ZoneId.of("America/Toronto"));

    private ComicRecordService comicRecords;
    private ComicStorageFacade storageFacade;
    private DownloaderFacade downloaderFacade;
    private RetrievalStatusService retrievalStatusService;
    private HttpServer server;
    private String baseUrl;
    private PromotionManifest manifest;
    private int manifestStatus;
    private final Map<String, String> lastQuery = new ConcurrentHashMap<>();
    private final Map<String, Integer> stripStatus = new ConcurrentHashMap<>();
    private final Map<String, String> transcripts = new ConcurrentHashMap<>();
    private final Map<String, String> altTexts = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() throws IOException {
        comicRecords = mock(ComicRecordService.class);
        storageFacade = mock(ComicStorageFacade.class);
        downloaderFacade = mock(DownloaderFacade.class);
        retrievalStatusService = mock(RetrievalStatusService.class);
        manifest = new PromotionManifest(YESTERDAY, TODAY, List.of());
        manifestStatus = 200;

        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/v1/promotion/manifest", exchange -> {
            if (!TOKEN.equals(exchange.getRequestHeaders().getFirst(DevInstance.TOKEN_HEADER))) {
                respond(exchange, 401, new byte[0]);
                return;
            }
            lastQuery.put("query", String.valueOf(exchange.getRequestURI().getRawQuery()));
            respond(exchange, manifestStatus, gson.toJson(manifest).getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/api/v1/promotion/strips/", exchange -> {
            String path = exchange.getRequestURI().getPath().substring("/api/v1/promotion/strips/".length());
            int status = stripStatus.getOrDefault(path, 200);
            String transcript = transcripts.get(path);
            if (transcript != null) {
                exchange.getResponseHeaders().add(DevInstance.TRANSCRIPT_HEADER, URLEncoder.encode(transcript, StandardCharsets.UTF_8));
            }
            String altText = altTexts.get(path);
            if (altText != null) {
                exchange.getResponseHeaders().add(DevInstance.ALT_TEXT_HEADER, URLEncoder.encode(altText, StandardCharsets.UTF_8));
            }
            respond(exchange, status, status == 200 ? IMAGE : new byte[0]);
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            exchange.getResponseBody().write(body);
        }
        exchange.close();
    }

    private DevPromotionService service(String url, String token) {
        return new DevPromotionService(comicRecords, storageFacade, downloaderFacade, retrievalStatusService, clock,
                new DevInstance(gson, HttpClient.newHttpClient(), url, token), 7);
    }

    private void givenWritesReach(Comic comic) {
        when(comicRecords.writeToFolder(eq(comic.getId()), any()))
                .thenAnswer(inv -> Optional.of(inv.<Function<Comic, SaveResult>>getArgument(1).apply(comic)));
    }

    private static Comic comic(int id, String name, String source, String identifier) {
        return Comic.builder().id(id).name(name).source(source).sourceIdentifier(identifier).build();
    }

    @Test
    void notConfigured_doesNothing() {
        PromotionResult result = service("", TOKEN).promote(1, null, null);

        assertThat(result.configured()).isFalse();
        verifyNoInteractions(storageFacade, comicRecords);
    }

    @Test
    void daysOutsideTheLimit_isRefused() {
        DevPromotionService service = service(baseUrl, TOKEN);

        assertThatThrownBy(() -> service.promote(8, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.promote(0, null, null)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(storageFacade);
    }

    @Test
    void promotesMissingStrips_matchingOnSourceAndIdentifier() {
        // Dev numbers the comic 3; here it's 42
        Comic garfield = comic(42, "Garfield", "gocomics", "garfield");
        when(comicRecords.getAllComics()).thenReturn(List.of(garfield));
        givenWritesReach(garfield);
        manifest = new PromotionManifest(YESTERDAY, TODAY,
                List.of(new PromotionManifest.ComicManifest("gocomics", "garfield", "Garfield", List.of(YESTERDAY, TODAY))));
        when(storageFacade.stripExists(any(), eq(YESTERDAY))).thenReturn(true);
        when(storageFacade.stripExists(any(), eq(TODAY))).thenReturn(false);
        when(storageFacade.saveStrip(any(), eq(TODAY), any(ComicSaveData.class))).thenReturn(SaveResult.saved());
        transcripts.put("gocomics/garfield/" + TODAY, "Jon: Hi, Garfield & Odie");
        altTexts.put("gocomics/garfield/" + TODAY, "Mondays, again");

        PromotionResult result = service(baseUrl, TOKEN).promote(2, null, null);

        assertThat(result).isEqualTo(new PromotionResult(true, 1, 1, 1, 0, 0, 0));
        ArgumentCaptor<ComicIdentifier> id = ArgumentCaptor.forClass(ComicIdentifier.class);
        ArgumentCaptor<ComicSaveData> data = ArgumentCaptor.forClass(ComicSaveData.class);
        verify(storageFacade).saveStrip(id.capture(), eq(TODAY), data.capture());
        verify(storageFacade, never()).saveStrip(any(), eq(YESTERDAY), any(ComicSaveData.class));
        assertThat(id.getValue().getId()).isEqualTo(42);
        assertThat(data.getValue().imageData()).isEqualTo(IMAGE);
        assertThat(data.getValue().text()).isEqualTo(new StripText("Jon: Hi, Garfield & Odie", "Mondays, again"));
        assertThat(lastQuery.get("query")).isEqualTo("from=" + YESTERDAY + "&to=" + TODAY + "&source=gocomics&sourceIdentifier=garfield");

        ArgumentCaptor<UnaryOperator<Comic>> change = ArgumentCaptor.captor();
        verify(comicRecords).updateComic(eq(42), change.capture());
        // Applied to the comic as it is then, which may have been edited since the run began
        Comic updated = change.getValue().apply(garfield.toBuilder().author("Edited").build());
        assertThat(updated.getNewest()).isEqualTo(TODAY);
        assertThat(updated.getOldest()).isEqualTo(TODAY);
        assertThat(updated.getAuthor()).isEqualTo("Edited");
        assertThat(change.getValue().apply(updated)).isSameAs(updated);

        ArgumentCaptor<ComicRetrievalRecord> record = ArgumentCaptor.forClass(ComicRetrievalRecord.class);
        verify(retrievalStatusService).recordRetrievalResult(record.capture());
        assertThat(record.getValue().getId()).isEqualTo("42_" + TODAY);
        assertThat(record.getValue().getComicDate()).isEqualTo(TODAY);
        assertThat(record.getValue().getSource()).isEqualTo("gocomics");
        assertThat(record.getValue().getStatus()).isEqualTo(ComicRetrievalStatus.SUCCESS);
        assertThat(record.getValue().getImageSize()).isEqualTo((long) IMAGE.length);
    }

    @Test
    void skipsDisabledComicsIndexedSourcesAndComicsNotHere() {
        Comic disabled = comic(1, "Disabled", "gocomics", "disabled").toBuilder().enabled(false).build();
        Comic freefall = comic(2, "Freefall", "freefall", "freefall");
        Comic kept = comic(3, "Kept", "gocomics", "kept");
        when(comicRecords.getAllComics()).thenReturn(List.of(disabled, freefall, kept));
        when(downloaderFacade.isIndexedSource("freefall")).thenReturn(true);
        manifest = new PromotionManifest(TODAY, TODAY, List.of(
                new PromotionManifest.ComicManifest("gocomics", "disabled", "Disabled", List.of(TODAY)),
                new PromotionManifest.ComicManifest("freefall", "freefall", "Freefall", List.of(TODAY)),
                new PromotionManifest.ComicManifest("gocomics", "devonly", "Dev Only", List.of(TODAY))));

        PromotionResult result = service(baseUrl, TOKEN).promote(1, "ALL", null);

        assertThat(result).isEqualTo(new PromotionResult(true, 0, 0, 0, 0, 0, 3));
        verify(storageFacade, never()).saveStrip(any(), any(), any(ComicSaveData.class));
        assertThat(lastQuery.get("query")).isEqualTo("from=" + TODAY + "&to=" + TODAY + "&source=gocomics&sourceIdentifier=kept");
    }

    @Test
    void sourceFilter_asksDevForThatSourceOnly() {
        when(comicRecords.getAllComics()).thenReturn(List.of(
                comic(1, "A", "gocomics", "a"), comic(2, "B", "gocomics", "b"), comic(3, "C", "comicskingdom", "c")));

        service(baseUrl, TOKEN).promote(1, "gocomics", null);

        assertThat(lastQuery.get("query")).isEqualTo("from=" + TODAY + "&to=" + TODAY + "&source=gocomics");
    }

    @Test
    void noMatchingComicsHere_skipsDev() {
        when(comicRecords.getAllComics()).thenReturn(List.of(comic(1, "A", "gocomics", "a")));

        PromotionResult result = service(baseUrl, TOKEN).promote(1, null, 99);

        assertThat(result.comics()).isZero();
        assertThat(lastQuery).isEmpty();
    }

    @Test
    void failedStripAndDuplicate_areCountedAndTheRunGoesOn() {
        Comic a = comic(1, "A", "gocomics", "a");
        when(comicRecords.getAllComics()).thenReturn(List.of(a));
        givenWritesReach(a);
        manifest = new PromotionManifest(YESTERDAY, TODAY,
                List.of(new PromotionManifest.ComicManifest("gocomics", "a", "A", List.of(YESTERDAY, TODAY))));
        stripStatus.put("gocomics/a/" + YESTERDAY, 404);
        when(storageFacade.saveStrip(any(), eq(TODAY), any(ComicSaveData.class))).thenReturn(SaveResult.duplicateSkipped(YESTERDAY.minusDays(3)));

        PromotionResult result = service(baseUrl, TOKEN).promote(2, null, null);

        assertThat(result).isEqualTo(new PromotionResult(true, 1, 0, 0, 1, 1, 0));
        verify(comicRecords, never()).updateComic(anyInt(), any());
        verifyNoInteractions(retrievalStatusService);
    }

    @Test
    void rejectedToken_failsTheRun() {
        when(comicRecords.getAllComics()).thenReturn(List.of(comic(1, "A", "gocomics", "a")));

        assertThatThrownBy(() -> service(baseUrl, "wrong").promote(1, null, null))
                .isInstanceOf(PromotionException.class)
                .hasMessageContaining("HTTP 401");
    }

    @Test
    void devErrorOrUnreachable_failsTheRun() {
        when(comicRecords.getAllComics()).thenReturn(List.of(comic(1, "A", "gocomics", "a")));
        manifestStatus = 500;

        assertThatThrownBy(() -> service(baseUrl, TOKEN).promote(1, null, null))
                .isInstanceOf(PromotionException.class)
                .hasMessageContaining("HTTP 500");

        server.stop(0);
        assertThatThrownBy(() -> service(baseUrl, TOKEN).promote(1, null, null))
                .isInstanceOf(PromotionException.class)
                .hasMessageContaining("Can't read the promotion manifest");
    }
}
