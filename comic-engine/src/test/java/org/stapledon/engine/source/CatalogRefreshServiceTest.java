package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;

import org.stapledon.common.dto.ComicItem;
import org.stapledon.common.dto.StartSource;
import org.stapledon.engine.source.CatalogRefreshService.RefreshResult;
import org.stapledon.engine.source.CatalogRefreshService.RefreshStatus;

class CatalogRefreshServiceTest extends SourceServiceTestBase {

    @Test
    void refreshStoresTheCatalog() {
        listInCatalog("one", "One", null);
        listInCatalog("two", "Two", null);

        RefreshResult result = refreshes.refresh("daily");

        assertThat(result.status()).isEqualTo(RefreshStatus.REFRESHED);
        assertThat(result.changes().added()).isEqualTo(2);
        assertThat(catalog.summary("daily").orElseThrow().catalogCount()).isEqualTo(2);
        assertThat(refreshes.isStale("daily", Duration.ofDays(7))).isFalse();
    }

    @Test
    void failedRefreshKeepsTheCatalogAndRecordsTheError() {
        listInCatalog("one", "One", null);
        refreshes.refresh("daily");
        daily.catalogFailure = new IOException("HTTP 503");

        RefreshResult result = refreshes.refresh("daily");

        assertThat(result.status()).isEqualTo(RefreshStatus.FAILED);
        assertThat(catalog.summary("daily").orElseThrow().lastError()).isEqualTo("HTTP 503");
        assertThat(catalog.summary("daily").orElseThrow().catalogCount()).isEqualTo(1);
    }

    @Test
    void unknownSourceAndNeverReadCatalogs() {
        assertThat(refreshes.refresh("nowhere").status()).isEqualTo(RefreshStatus.UNKNOWN_SOURCE);
        assertThat(refreshes.isStale("daily", Duration.ofDays(7))).isTrue();
    }

    @Test
    void refreshKeepsEditsMadeWhileItRan() {
        stored.put(1, ComicItem.builder().id(1).name("One").source("daily").sourceIdentifier("one").build());
        listInCatalog("one", "One", LocalDate.of(2001, 2, 3));
        duringTheNextUpdate = () -> stored.computeIfPresent(1, (_, current) -> current.toBuilder().active(false).author("Admin's author")
                .sourceStartDate(LocalDate.of(2010, 1, 1)).startSource(StartSource.MANUAL).build());

        refreshes.refresh("daily");

        ComicItem comic = stored.get(1);
        assertThat(comic.isActive()).isFalse();
        assertThat(comic.getAuthor()).isEqualTo("Admin's author");
        assertThat(comic.getSourceStartDate()).isEqualTo(LocalDate.of(2010, 1, 1));
        assertThat(comic.getStartSource()).isEqualTo(StartSource.MANUAL);
    }

    @Test
    void refreshGivesConfiguredComicsTheCatalogStart() {
        stored.put(1, ComicItem.builder().id(1).name("One").source("daily").sourceIdentifier("one").build());
        listInCatalog("one", "One", LocalDate.of(2001, 2, 3));

        refreshes.refresh("daily");

        assertThat(stored.get(1).getSourceStartDate()).isEqualTo(LocalDate.of(2001, 2, 3));
        assertThat(stored.get(1).getStartSource()).isEqualTo(StartSource.DETECTED);
    }

    @Test
    void refreshFillsInMissingOrPlaceholderAuthorsFromTheCatalog() {
        stored.put(1, ComicItem.builder().id(1).name("One").source("daily").sourceIdentifier("one").build());
        stored.put(2, ComicItem.builder().id(2).name("Two").source("daily").sourceIdentifier("two").author("DAILY").build());
        stored.put(3, ComicItem.builder().id(3).name("Three").source("daily").sourceIdentifier("three").author("Jane Artist").build());
        listInCatalog("one", "One", null);
        listInCatalog("two", "Two", null);
        listInCatalog("three", "Three", null);

        refreshes.refresh("daily");

        assertThat(stored.get(1).getAuthor()).isEqualTo("Someone");
        // The source's own name is a placeholder
        assertThat(stored.get(2).getAuthor()).isEqualTo("Someone");
        assertThat(stored.get(3).getAuthor()).isEqualTo("Jane Artist");
    }
}
