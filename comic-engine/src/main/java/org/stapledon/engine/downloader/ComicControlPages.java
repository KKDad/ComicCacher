package org.stapledon.engine.downloader;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the pages of a comic on the ComicControl CMS. {@code /comic/archive} lists every strip's date and page, and a strip's page has the image as
 * {@code img#cc-comic}, with the hover text as its title.
 */
final class ComicControlPages {

    private static final DateTimeFormatter SITE_DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US);
    private static final Pattern SITE_DATE = Pattern.compile("([A-Z][a-z]+ \\d{1,2}, \\d{4})");

    private ComicControlPages() {
    }

    /**
     * A strip as its page shows it: the date it was posted, the image's address and its hover text.
     */
    record Strip(LocalDate posted, String imageUrl, String altText) {
    }

    /**
     * The archive page's strip pages by date. A date with two strips gets the later one.
     *
     * @throws IOException if it lists none (the page's layout has likely changed)
     */
    static NavigableMap<LocalDate, String> stripPages(Document archive, String baseUrl) throws IOException {
        NavigableMap<LocalDate, String> pages = new TreeMap<>();
        // Listed oldest first, so a later strip of the same day replaces an earlier one
        for (Element option : archive.select("option[value^=comic/]")) {
            siteDate(option.text()).ifPresent(date -> pages.put(date, baseUrl + "/" + option.attr("value")));
        }
        if (pages.isEmpty()) {
            throw new IOException("No strips listed on " + archive.location());
        }
        return pages;
    }

    /**
     * The strip on a page, or empty when the page lacks the image or the date.
     */
    static Optional<Strip> strip(Document page) {
        Element image = page.selectFirst("img#cc-comic");
        return Optional.ofNullable(page.selectFirst(".cc-publishtime"))
                .flatMap(time -> siteDate(time.text()))
                .filter(_ -> image != null)
                // Some old file names hold spaces
                .map(posted -> new Strip(posted, image.absUrl("src").replace(" ", "%20"), image.attr("title")));
    }

    /**
     * The first date written the site's way ("December 21, 2026") in {@code text}.
     */
    private static Optional<LocalDate> siteDate(String text) {
        Matcher date = SITE_DATE.matcher(text);
        return date.find() ? Optional.of(LocalDate.parse(date.group(1), SITE_DATE_FORMAT)) : Optional.empty();
    }
}
