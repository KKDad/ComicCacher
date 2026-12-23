package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.StartSource;
import org.stapledon.engine.source.SourceCatalogService.AddResult;
import org.stapledon.engine.source.SourceCatalogService.CatalogRow;

class SourceCatalogServiceTest extends SourceServiceTestBase {

    @Test
    void catalogJoinsConfiguredComicsAndListsOrphans() {
        listInCatalog("one", "One", null);
        listInCatalog("two", "Two", null);
        refreshes.refresh("daily");
        stored.put(1, Comic.builder().id(1).name("One").source("daily").build());
        stored.put(2, Comic.builder().id(2).name("Gone").source("daily").sourceIdentifier("gone").build());

        List<CatalogRow> rows = catalog.catalog("daily");

        assertThat(rows).extracting(CatalogRow::identifier).containsExactly("one", "two");
        assertThat(rows.getFirst().comic().getId()).isEqualTo(1);
        assertThat(rows.getLast().comic()).isNull();
        assertThat(catalog.orphans("daily")).extracting(Comic::getName).containsExactly("Gone");
        assertThat(catalog.summary("daily").orElseThrow().configuredCount()).isEqualTo(2);
    }

    @Test
    void addFromCatalogUsesTheCatalogsDetailsAndStart() {
        listInCatalog("one", "One", LocalDate.of(2001, 2, 3));
        refreshes.refresh("daily");

        AddResult result = catalog.addFromCatalog("daily", "one", true, false);

        assertThat(result.problems()).isEmpty();
        Comic comic = result.comic();
        assertThat(comic.getName()).isEqualTo("One");
        assertThat(comic.getAuthor()).isEqualTo("Someone");
        assertThat(comic.getSource()).isEqualTo("daily");
        assertThat(comic.getSourceIdentifier()).isEqualTo("one");
        assertThat(comic.isActive()).isTrue();
        assertThat(comic.isEnabled()).isFalse();
        assertThat(comic.getSourceStartDate()).isEqualTo(LocalDate.of(2001, 2, 3));
        assertThat(comic.getStartSource()).isEqualTo(StartSource.DETECTED);
        verify(comicAvatars).fetchAvatar(comic.getId());
        // Null, not empty, for a source that names no schedule
        assertThat(comic.getPublicationDays()).isNull();
    }

    @Test
    void addFromCatalogCopiesTheSourcesPublicationDays() {
        daily.publicationDays.add(DayOfWeek.MONDAY);
        daily.publicationDays.add(DayOfWeek.FRIDAY);
        listInCatalog("one", "One", null);
        refreshes.refresh("daily");

        Comic comic = catalog.addFromCatalog("daily", "one", true, true).comic();

        assertThat(comic.getPublicationDays()).containsExactly(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
    }

    @Test
    void addFromCatalogDetectsTheStartWhenTheCatalogHasNone() {
        listInCatalog("one", "One", null);
        daily.starts.put("one", StartInfo.ofDate(LocalDate.of(1999, 1, 1)));
        refreshes.refresh("daily");

        Comic comic = catalog.addFromCatalog("daily", "one", true, true).comic();

        assertThat(stored.get(comic.getId()).getSourceStartDate()).isEqualTo(LocalDate.of(1999, 1, 1));
        assertThat(stored.get(comic.getId()).getStartSource()).isEqualTo(StartSource.DETECTED);
    }

    @Test
    void addFromCatalogStartsANumberedComicWhereItsSourceIsKnownToStart() {
        numbered.catalogEntries.add(new SourceCatalogEntry("freefall", "Freefall", null, null, null));
        numbered.knownStart = StartInfo.ofStripNumber(79);
        refreshes.refresh("numbered");

        Comic comic = catalog.addFromCatalog("numbered", "freefall", true, true).comic();

        assertThat(comic.getFirstStripNumber()).isEqualTo(79);
        assertThat(comic.getStartSource()).isEqualTo(StartSource.DETECTED);
    }

    @ParameterizedTest
    @CsvSource(value = {"NULL, NULL", "79, DETECTED"}, nullValues = "NULL")
    void addFromCatalogDetectsANumberedStartThatIsntKnown(Integer found, StartSource source) {
        numbered.catalogEntries.add(new SourceCatalogEntry("freefall", "Freefall", null, null, null));
        if (found != null) {
            numbered.starts.put("freefall", StartInfo.ofStripNumber(found));
        }
        refreshes.refresh("numbered");

        Comic comic = catalog.addFromCatalog("numbered", "freefall", true, true).comic();

        assertThat(comic.getStartSource()).isNull();
        assertThat(stored.get(comic.getId()).getFirstStripNumber()).isEqualTo(found);
        assertThat(stored.get(comic.getId()).getStartSource()).isEqualTo(source);
    }

    @Test
    void addFromCatalogRefusesUnknownAndDuplicateComics() {
        listInCatalog("one", "One", null);
        refreshes.refresh("daily");

        assertThat(catalog.addFromCatalog("daily", "missing", true, true).problems()).extracting(p -> p.field()).containsExactly("identifier");
        catalog.addFromCatalog("daily", "one", true, true);
        assertThat(catalog.addFromCatalog("daily", "one", true, true).problems()).isNotEmpty();
        assertThat(stored).hasSize(1);
    }

    @Test
    void addFromCatalogCopiesACachedThumbnailAsTheAvatar() {
        listInCatalog("one", "One", null);
        refreshes.refresh("daily");
        byte[] image = {1, 2, 3};
        when(thumbnails.load("daily", "one")).thenReturn(Optional.of(new CatalogThumbnailService.Thumbnail(image, "image/png")));
        when(comicAvatars.saveAvatar(anyInt(), eq(image))).thenReturn(true);

        Comic comic = catalog.addFromCatalog("daily", "one", true, true).comic();

        verify(comicAvatars).saveAvatar(comic.getId(), image);
        verify(comicAvatars, never()).fetchAvatar(anyInt());
    }

    @Test
    void addFromCatalogCopiesTheDescription() {
        daily.catalogEntries.add(new SourceCatalogEntry("one", "One", null, null, null, new CatalogDetails("About one", List.of("Humor"))));
        refreshes.refresh("daily");

        AddResult result = catalog.addFromCatalog("daily", "one", true, true);

        assertThat(result.comic().getDescription()).isEqualTo("About one");
    }
}
