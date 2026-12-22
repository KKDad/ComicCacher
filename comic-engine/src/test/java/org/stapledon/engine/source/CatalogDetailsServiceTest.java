package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.jsoup.HttpStatusException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.engine.downloader.RateLimitedException;

class CatalogDetailsServiceTest extends SourceServiceTestBase {

    private CatalogDetailsService details;

    @BeforeEach
    void setUp() {
        details = new CatalogDetailsService(registry, repository, comics, CLOCK);
    }

    private void listWithoutDetails(String... identifiers) {
        daily.fetchesDetails = true;
        for (String identifier : identifiers) {
            listInCatalog(identifier, identifier, null);
        }
        refreshes.refresh("daily");
    }

    @Test
    void fetchDueDetailsReadsAndKeepsThemForThirtyToNinetyDays() {
        listWithoutDetails("one");
        daily.details.put("one", new CatalogDetails("A comic", List.of("Humor")));

        assertThat(details.fetchDueDetails(10)).isEqualTo(1);

        SourceCatalogState.Entry entry = repository.find("daily").orElseThrow().getEntries().get("one");
        assertThat(entry.getDescription()).isEqualTo("A comic");
        assertThat(entry.getTags()).containsExactly("Humor");
        assertThat(entry.getDetailsExpireAt()).isBetween(NOW.atOffset(ZoneOffset.UTC).plusDays(CatalogDetailsService.DETAILS_MIN_DAYS),
                NOW.atOffset(ZoneOffset.UTC).plusDays(CatalogDetailsService.DETAILS_MAX_DAYS));
        // Not due again until it expires
        assertThat(details.fetchDueDetails(10)).isZero();
        assertThat(daily.detailsRequests).containsExactly("one");
    }

    @Test
    void fetchDueDetailsIsLimitedPerSourceAndConfiguredComicsGoFirst() {
        listWithoutDetails("aaa", "bbb", "zzz");
        stored.put(1, ComicItem.builder().id(1).name("Zzz").source("daily").sourceIdentifier("zzz").build());

        details.fetchDueDetails(2);

        assertThat(daily.detailsRequests).containsExactly("zzz", "aaa");
    }

    @Test
    void fetchDueDetailsStopsTheSourceAtARateLimit() {
        listWithoutDetails("one", "two");
        daily.detailsFailures.put("one", new RateLimitedException("https://daily.example/one/about", Optional.empty()));

        assertThat(details.fetchDueDetails(10)).isZero();

        assertThat(daily.detailsRequests).containsExactly("one");
        // Still due: a 429 says nothing about the comic
        assertThat(repository.find("daily").orElseThrow().getEntries().get("one").getDetailsExpireAt()).isNull();
    }

    @Test
    void fetchDueDetailsStopsTheSourceAfterThreeBlockedInARow() {
        // The first 403 is followed by a success, so it doesn't count towards the three in a row
        listWithoutDetails("a", "b", "c", "d", "e", "f");
        daily.details.put("b", new CatalogDetails("B", List.of()));
        for (String blocked : List.of("a", "c", "d", "e")) {
            daily.detailsFailures.put(blocked, new HttpStatusException("HTTP error fetching URL", 403, "https://daily.example/" + blocked));
        }

        assertThat(details.fetchDueDetails(10)).isEqualTo(1);

        assertThat(daily.detailsRequests).containsExactly("a", "b", "c", "d", "e");
    }

    @Test
    void aFailedDetailsReadIsRetriedTheNextDayAndTheRestContinue() {
        listWithoutDetails("one", "two");
        daily.detailsFailures.put("one", new IOException("HTTP 500"));
        daily.details.put("two", new CatalogDetails("Two", List.of()));

        assertThat(details.fetchDueDetails(10)).isEqualTo(1);

        assertThat(repository.find("daily").orElseThrow().getEntries().get("one").getDetailsExpireAt()).isEqualTo(NOW.atOffset(ZoneOffset.UTC).plusDays(1));
        assertThat(daily.detailsRequests).containsExactly("one", "two");
    }

    @Test
    void sourcesWithoutADetailsFetcherAreSkippedAndNotDue() {
        listInCatalog("one", "One", null);
        refreshes.refresh("daily");

        assertThat(details.fetchDueDetails(10)).isZero();
        assertThat(daily.detailsRequests).isEmpty();
        assertThat(details.hasDueBackgroundWork()).isFalse();
    }

    @Test
    void dueDetailsAreBackgroundWork() {
        listWithoutDetails("one");

        assertThat(details.hasDueBackgroundWork()).isTrue();
    }
}
