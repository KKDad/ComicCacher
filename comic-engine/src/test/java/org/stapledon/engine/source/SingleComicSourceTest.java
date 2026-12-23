package org.stapledon.engine.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import org.stapledon.common.dto.Comic;
import org.stapledon.engine.downloader.CtrlAltDelDownloaderStrategy;
import org.stapledon.engine.downloader.CyanideAndHappinessDownloaderStrategy;
import org.stapledon.engine.downloader.FreefallDownloaderStrategy;
import org.stapledon.engine.downloader.GirlsWithSlingshotsDownloaderStrategy;
import org.stapledon.engine.downloader.KevinAndKellDownloaderStrategy;
import org.stapledon.engine.downloader.PennyArcadeDownloaderStrategy;
import org.stapledon.engine.downloader.QuestionableContentDownloaderStrategy;
import org.stapledon.engine.downloader.SchlockMercenaryDownloaderStrategy;
import org.stapledon.engine.downloader.SmbcDownloaderStrategy;
import org.stapledon.engine.downloader.TheOatmealDownloaderStrategy;
import org.stapledon.engine.downloader.WildeLifeDownloaderStrategy;
import org.stapledon.engine.downloader.XkcdDownloaderStrategy;

class SingleComicSourceTest {

    private static final List<DayOfWeek> MON_WED_FRI = List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);

    static Stream<Arguments> sources() {
        LocalDate kevinAndKellStart = LocalDate.of(1995, 9, 3);
        LocalDate pennyArcadeStart = LocalDate.of(1998, 11, 18);
        LocalDate cyanideStart = LocalDate.of(2005, 1, 26);
        LocalDate smbcStart = LocalDate.of(2002, 9, 5);
        LocalDate ctrlAltDelStart = LocalDate.of(2002, 10, 23);
        return Stream.of(
                arguments(new TheOatmealSource(mock(TheOatmealDownloaderStrategy.class)), true, "https://theoatmeal.com/", List.of(),
                        new SourceCatalogEntry("theoatmeal", "The Oatmeal", "Matthew Inman", null, null), StartInfo.ofStripNumber(1)),
                arguments(new SchlockMercenarySource(mock(SchlockMercenaryDownloaderStrategy.class)), true, "https://www.schlockmercenary.com/", List.of(),
                        new SourceCatalogEntry("schlockmercenary", "Schlock Mercenary", "Howard Tayler", null, null), StartInfo.ofStripNumber(1)),
                arguments(new CtrlAltDelSource(mock(CtrlAltDelDownloaderStrategy.class)), false, "https://cad-comic.com/comic/", MON_WED_FRI,
                        new SourceCatalogEntry("ctrlaltdel", "Ctrl+Alt+Del", "Tim Buckley", null, ctrlAltDelStart), StartInfo.ofDate(ctrlAltDelStart)),
                arguments(new WildeLifeSource(mock(WildeLifeDownloaderStrategy.class)), true, "https://www.wildelifecomic.com/", List.of(),
                        new SourceCatalogEntry("wildelife", "Wilde Life", "Pascalle Lepas", null, null), StartInfo.ofStripNumber(1)),
                arguments(new GirlsWithSlingshotsSource(mock(GirlsWithSlingshotsDownloaderStrategy.class)), true, "https://www.girlswithslingshots.com/", List.of(),
                        new SourceCatalogEntry("girlswithslingshots", "Girls with Slingshots", "Danielle Corsetto", null, null), StartInfo.ofStripNumber(1)),
                arguments(new SmbcSource(mock(SmbcDownloaderStrategy.class)), false, "https://www.smbc-comics.com/", List.of(),
                        new SourceCatalogEntry("smbc", "Saturday Morning Breakfast Cereal", "Zach Weinersmith", null, smbcStart), StartInfo.ofDate(smbcStart)),
                arguments(new CyanideAndHappinessSource(mock(CyanideAndHappinessDownloaderStrategy.class)), false, "https://explosm.net/comics/latest", List.of(),
                        new SourceCatalogEntry("cyanideandhappiness", "Cyanide & Happiness", "Explosm", null, cyanideStart), StartInfo.ofDate(cyanideStart)),
                arguments(new FreefallSource(mock(FreefallDownloaderStrategy.class)), true, "https://freefall.purrsia.com/", List.of(),
                        new SourceCatalogEntry("freefall", "Freefall", "Mark Stanley", null, null), StartInfo.ofStripNumber(1)),
                arguments(new XkcdSource(mock(XkcdDownloaderStrategy.class)), true, "https://xkcd.com/", List.of(),
                        new SourceCatalogEntry("xkcd", "xkcd", "Randall Munroe", null, null), StartInfo.ofStripNumber(1)),
                arguments(new QuestionableContentSource(mock(QuestionableContentDownloaderStrategy.class)), true, "https://www.questionablecontent.net/", List.of(),
                        new SourceCatalogEntry("questionablecontent", "Questionable Content", "Jeph Jacques", null, null), StartInfo.ofStripNumber(79)),
                arguments(new KevinAndKellSource(mock(KevinAndKellDownloaderStrategy.class)), false, "https://www.kevinandkell.com/", List.of(),
                        new SourceCatalogEntry("kevinandkell", "Kevin and Kell", "Bill Holbrook", null, kevinAndKellStart), StartInfo.ofDate(kevinAndKellStart)),
                arguments(new PennyArcadeSource(mock(PennyArcadeDownloaderStrategy.class)), false, "https://www.penny-arcade.com/comic", MON_WED_FRI,
                        new SourceCatalogEntry("pennyarcade", "Penny Arcade", "Mike Krahulik and Jerry Holkins", null, pennyArcadeStart),
                        StartInfo.ofDate(pennyArcadeStart)));
    }

    @ParameterizedTest(name = "{4}")
    @MethodSource("sources")
    void describesItsOneComic(ComicSource source, boolean indexed, String siteUrl, List<DayOfWeek> publicationDays, SourceCatalogEntry comic, StartInfo start)
            throws IOException {
        // Whatever the configured comic is called, it is this source's one comic
        Comic configured = Comic.builder().id(42).name("Renamed").source(comic.identifier()).build();

        assertThat(source.id()).isEqualTo(comic.identifier());
        assertThat(source.displayName()).isEqualTo(comic.name());
        assertThat(source.indexed()).isEqualTo(indexed);
        assertThat(source.identifierFor(configured)).isEqualTo(comic.identifier());
        assertThat(source.comicPageUrl(comic.identifier())).isEqualTo(siteUrl);
        assertThat(source.imageHosts()).isEmpty();
        assertThat(source.publicationDays()).isEqualTo(publicationDays);
        assertThat(source.catalog().orElseThrow().catalogUrl()).isEqualTo(siteUrl);
        assertThat(source.catalog().orElseThrow().isBuiltIn()).isTrue();
        assertThat(source.catalog().orElseThrow().fetch()).containsExactly(comic);
        assertThat(source.startDetector().orElseThrow().detect(configured)).contains(start);
        assertThat(source.knownStart()).contains(start);
        assertThat(source.detailsFetcher()).isEmpty();
    }
}
