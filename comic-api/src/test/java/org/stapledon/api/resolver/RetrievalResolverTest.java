package org.stapledon.api.resolver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.stapledon.api.dto.ErrorCode;
import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.ComicRetrievalRecord;
import org.stapledon.common.dto.ComicRetrievalStatus;
import org.stapledon.common.dto.FirstFailure;
import org.stapledon.common.service.RetrievalStatusService;
import org.stapledon.core.comic.service.RetrievalHealthService;
import org.stapledon.engine.management.ManagementFacade;
import org.stapledon.engine.management.StripRetryService;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Tests for RetrievalResolver.
 */
@ExtendWith(MockitoExtension.class)
class RetrievalResolverTest {

    @Mock
    private RetrievalStatusService retrievalStatusService;

    @Mock
    private RetrievalHealthService retrievalHealthService;

    @Mock
    private StripRetryService stripRetryService;

    @Mock
    private ManagementFacade managementFacade;

    private RetrievalResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new RetrievalResolver(retrievalStatusService, retrievalHealthService, stripRetryService, managementFacade);
    }

    // =========================================================================
    // retrievalRecords
    // =========================================================================

    @Test
    void retrievalRecordsReturnsEmptyListWhenNoRecords() {
        when(retrievalStatusService.getRetrievalRecords(isNull(), isNull(), isNull(), isNull(), eq(100)))
                .thenReturn(List.of());

        List<RetrievalResolver.RetrievalRecordDto> result = resolver.retrievalRecords(null, null, null, null, null);

        assertThat(result).isEmpty();
    }

    @Test
    void retrievalRecordsMapsFieldsCorrectly() {
        var record = ComicRetrievalRecord.success(
                1, "Garfield", LocalDate.of(2024, 1, 15), "gocomics", 150L, 52428L);

        when(retrievalStatusService.getRetrievalRecords(isNull(), isNull(), isNull(), isNull(), eq(100)))
                .thenReturn(List.of(record));

        List<RetrievalResolver.RetrievalRecordDto> result = resolver.retrievalRecords(null, null, null, null, null);

        assertThat(result).hasSize(1);
        RetrievalResolver.RetrievalRecordDto mapped = result.getFirst();
        assertThat(mapped.comicName()).isEqualTo("Garfield");
        assertThat(mapped.comicDate()).isEqualTo(LocalDate.of(2024, 1, 15));
        assertThat(mapped.source()).isEqualTo("gocomics");
        assertThat(mapped.status()).isEqualTo(ComicRetrievalStatus.SUCCESS);
        assertThat(mapped.retrievalDurationMs()).isEqualTo(150.0);
        assertThat(mapped.imageSize()).isEqualTo(52428.0);
    }

    @Test
    void retrievalRecordsMapsTheAttemptHistory() {
        var firstFailure = new FirstFailure(ComicRetrievalStatus.RATE_LIMITED, OffsetDateTime.parse("2024-01-15T12:00:00Z"));
        var record = ComicRetrievalRecord.success(1, "Garfield", LocalDate.of(2024, 1, 15), "gocomics", 150L, 52428L).toBuilder()
                .attempts(3)
                .firstFailure(firstFailure)
                .build();
        when(retrievalStatusService.getRetrievalRecords(isNull(), isNull(), isNull(), isNull(), eq(100)))
                .thenReturn(List.of(record));

        var mapped = resolver.retrievalRecords(null, null, null, null, null).getFirst();

        assertThat(mapped.attempts()).isEqualTo(3);
        assertThat(mapped.firstFailure()).isEqualTo(firstFailure);
    }

    @Test
    void retrievalRecordsPassesLimitToService() {
        when(retrievalStatusService.getRetrievalRecords(isNull(), isNull(), isNull(), isNull(), eq(50)))
                .thenReturn(List.of());

        resolver.retrievalRecords(null, null, null, null, 50);

        verify(retrievalStatusService).getRetrievalRecords(isNull(), isNull(), isNull(), isNull(), eq(50));
    }

    @Test
    void retrievalRecordsDefaultsLimitTo100() {
        when(retrievalStatusService.getRetrievalRecords(isNull(), isNull(), isNull(), isNull(), eq(100)))
                .thenReturn(List.of());

        resolver.retrievalRecords(null, null, null, null, null);

        verify(retrievalStatusService).getRetrievalRecords(isNull(), isNull(), isNull(), isNull(), eq(100));
    }

    // =========================================================================
    // retrievalRecord
    // =========================================================================

    @Test
    void retrievalRecordReturnsNullWhenNotFound() {
        when(retrievalStatusService.getRetrievalRecord("nonexistent")).thenReturn(Optional.empty());

        RetrievalResolver.RetrievalRecordDto result = resolver.retrievalRecord("nonexistent");

        assertThat(result).isNull();
    }

    @Test
    void retrievalRecordReturnsMappedRecord() {
        var record = ComicRetrievalRecord.success(
                2, "Peanuts", LocalDate.of(2024, 3, 10), "gocomics", 200L, 30000L);

        when(retrievalStatusService.getRetrievalRecord("Peanuts_2024-03-10")).thenReturn(Optional.of(record));

        RetrievalResolver.RetrievalRecordDto result = resolver.retrievalRecord("Peanuts_2024-03-10");

        assertThat(result).isNotNull();
        assertThat(result.comicName()).isEqualTo("Peanuts");
        assertThat(result.status()).isEqualTo(ComicRetrievalStatus.SUCCESS);
    }

    // =========================================================================
    // retrievalRecordsForComic
    // =========================================================================

    @Test
    void retrievalRecordsForComicDefaultsLimitTo20() {
        when(retrievalStatusService.getRetrievalRecords(eq("Garfield"), isNull(), isNull(), isNull(), eq(20)))
                .thenReturn(List.of());

        resolver.retrievalRecordsForComic("Garfield", null);

        verify(retrievalStatusService).getRetrievalRecords(eq("Garfield"), isNull(), isNull(), isNull(), eq(20));
    }

    // =========================================================================
    // retrievalSummary
    // =========================================================================

    @Test
    void retrievalSummaryBuildsSummaryFromServiceData() {
        Map<ComicRetrievalStatus, Long> countsByStatus = Map.of(
                ComicRetrievalStatus.SUCCESS, 90L,
                ComicRetrievalStatus.NETWORK_ERROR, 10L);

        Map<String, Object> rawSummary = Map.of(
                "totalCount", 100,
                "countsByStatus", countsByStatus,
                "successRate", 0.9,
                "averageDurationMillis", 250.0,
                "countsByComic", Map.of("Garfield", Map.of(
                        ComicRetrievalStatus.SUCCESS, 20L,
                        ComicRetrievalStatus.NETWORK_ERROR, 5L,
                        ComicRetrievalStatus.COMIC_UNAVAILABLE, 2L)));

        when(retrievalStatusService.getRetrievalSummary(isNull(), isNull())).thenReturn(rawSummary);

        RetrievalResolver.RetrievalSummaryDto result = resolver.retrievalSummary(null, null);

        assertThat(result.totalAttempts()).isEqualTo(100);
        assertThat(result.successCount()).isEqualTo(90);
        assertThat(result.successRate()).isEqualTo(90.0);
        assertThat(result.averageDurationMs()).isEqualTo(250.0);
        assertThat(result.byComic()).containsExactly(new RetrievalResolver.ComicRetrievalSummaryDto("Garfield", 27, 20, 5));
    }

    @Test
    void retrievalSummaryHandlesEmptyData() {
        Map<String, Object> rawSummary = Map.of(
                "totalCount", 0,
                "countsByStatus", Map.of(),
                "successRate", 0.0,
                "averageDurationMillis", 0.0,
                "countsByComic", Map.of());

        when(retrievalStatusService.getRetrievalSummary(isNull(), isNull())).thenReturn(rawSummary);

        RetrievalResolver.RetrievalSummaryDto result = resolver.retrievalSummary(null, null);

        assertThat(result.totalAttempts()).isEqualTo(0);
        assertThat(result.successCount()).isEqualTo(0);
        assertThat(result.averageDurationMs()).isNull();
    }

    // =========================================================================
    // retrievalHealth
    // =========================================================================

    @Test
    void retrievalHealthDefaultsToThirtyDaysAndTwentyErrors() {
        var health = new RetrievalHealthService.RetrievalHealth(LocalDate.of(2026, 10, 8), null, List.of(), List.of(), List.of());
        when(retrievalHealthService.getHealth(30, 20)).thenReturn(health);

        assertThat(resolver.retrievalHealth(null, null)).isSameAs(health);
    }

    @Test
    void retrievalHealthPassesArguments() {
        var health = new RetrievalHealthService.RetrievalHealth(LocalDate.of(2026, 10, 8), null, List.of(), List.of(), List.of());
        when(retrievalHealthService.getHealth(7, 5)).thenReturn(health);

        assertThat(resolver.retrievalHealth(7, 5)).isSameAs(health);
    }

    // =========================================================================
    // Status enum mapping (now 1:1 — no lossy mapping)
    // =========================================================================

    record StatusMappingCase(String label, ComicRetrievalStatus javaStatus, ComicRetrievalStatus expectedGraphql) {
    }

    static Stream<StatusMappingCase> statusMappingCases() {
        return Stream.of(
                new StatusMappingCase("SUCCESS maps to SUCCESS", ComicRetrievalStatus.SUCCESS, ComicRetrievalStatus.SUCCESS),
                new StatusMappingCase("NETWORK_ERROR maps to NETWORK_ERROR", ComicRetrievalStatus.NETWORK_ERROR, ComicRetrievalStatus.NETWORK_ERROR),
                new StatusMappingCase("RATE_LIMITED maps to RATE_LIMITED", ComicRetrievalStatus.RATE_LIMITED, ComicRetrievalStatus.RATE_LIMITED),
                new StatusMappingCase("PARSING_ERROR maps to PARSING_ERROR", ComicRetrievalStatus.PARSING_ERROR, ComicRetrievalStatus.PARSING_ERROR),
                new StatusMappingCase("COMIC_UNAVAILABLE maps to COMIC_UNAVAILABLE", ComicRetrievalStatus.COMIC_UNAVAILABLE, ComicRetrievalStatus.COMIC_UNAVAILABLE),
                new StatusMappingCase("AUTHENTICATION_ERROR maps to AUTHENTICATION_ERROR", ComicRetrievalStatus.AUTHENTICATION_ERROR, ComicRetrievalStatus.AUTHENTICATION_ERROR),
                new StatusMappingCase("STORAGE_ERROR maps to STORAGE_ERROR", ComicRetrievalStatus.STORAGE_ERROR, ComicRetrievalStatus.STORAGE_ERROR),
                new StatusMappingCase("UNKNOWN_ERROR maps to UNKNOWN_ERROR", ComicRetrievalStatus.UNKNOWN_ERROR, ComicRetrievalStatus.UNKNOWN_ERROR)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("statusMappingCases")
    void statusMapping(StatusMappingCase tc) {
        var record = ComicRetrievalRecord.builder()
                .id("test_2024-01-01")
                .comicName("test")
                .comicDate(LocalDate.of(2024, 1, 1))
                .status(tc.javaStatus)
                .build();

        when(retrievalStatusService.getRetrievalRecords(isNull(), isNull(), isNull(), isNull(), eq(100)))
                .thenReturn(List.of(record));

        List<RetrievalResolver.RetrievalRecordDto> result = resolver.retrievalRecords(null, null, null, null, null);

        assertThat(result.getFirst().status()).isEqualTo(tc.expectedGraphql);
    }

    // =========================================================================
    // Mutations
    // =========================================================================

    @Test
    void deleteRetrievalRecordDelegatesToService() {
        when(retrievalStatusService.deleteRetrievalRecord("test_id")).thenReturn(true);

        var result = resolver.deleteRetrievalRecord("test_id");

        assertThat(result.success()).isTrue();
        verify(retrievalStatusService).deleteRetrievalRecord("test_id");
    }

    @ParameterizedTest
    @CsvSource({"7,7", ",7", "30,30"})
    void purgeRetrievalRecordsUsesCorrectDays(Integer input, int expectedDays) {
        when(retrievalStatusService.purgeOldRecords(expectedDays)).thenReturn(5);

        var result = resolver.purgeRetrievalRecords(input);

        assertThat(result.purgedCount()).isEqualTo(5);
        verify(retrievalStatusService).purgeOldRecords(expectedDays);
    }

    @ParameterizedTest
    @CsvSource({
        "ALREADY_ON_DISK, date, VALIDATION_ERROR",
        "COMIC_NOT_FOUND, comicId, COMIC_NOT_FOUND",
        "FUTURE_DATE, date, VALIDATION_ERROR",
        "NO_SOURCE, comicId, VALIDATION_ERROR",
        "NUMBERED_SOURCE, comicId, VALIDATION_ERROR",
        "QUEUE_FULL, comicId,"
    })
    void retryComicRetrievalReportsWhyItWasRefused(StripRetryService.Outcome outcome, String field, ErrorCode code) {
        LocalDate date = LocalDate.of(2024, 1, 15);
        when(stripRetryService.request(3, date)).thenReturn(outcome);

        var result = resolver.retryComicRetrieval(3, date);

        assertThat(result.queued()).isFalse();
        assertThat(result.errors()).singleElement().satisfies(error -> {
            assertThat(error.field()).isEqualTo(field);
            assertThat(error.code()).isEqualTo(code);
        });
    }

    @Test
    void retryComicRetrievalQueues() {
        LocalDate date = LocalDate.of(2024, 1, 15);
        ComicItem comic = ComicItem.builder().id(3).name("Garfield").build();
        when(stripRetryService.request(3, date)).thenReturn(StripRetryService.Outcome.QUEUED);
        when(managementFacade.getComic(3)).thenReturn(Optional.of(comic));

        var result = resolver.retryComicRetrieval(3, date);

        assertThat(result.queued()).isTrue();
        assertThat(result.comic()).isSameAs(comic);
        assertThat(result.errors()).isEmpty();
    }
}
