package org.stapledon.engine.downloader;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

import org.stapledon.common.config.properties.DownloaderProperties;
import org.stapledon.common.dto.ComicDownloadRequest;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;

/**
 * Strategy implementation for downloading Cyanide &amp; Happiness (explosm.net). Strip pages are named by title, but the {@code /comics} page carries the
 * whole archive, with each strip's publication time and image file, so a strip costs one image request once the archive has been read. A date with two
 * strips gets the later one.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class CyanideAndHappinessDownloaderStrategy extends AbstractDailyDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "cyanideandhappiness";
    static final String ARCHIVE_URL = "https://explosm.net/comics";
    /** Where the images of strips from before the site's current image host are kept. */
    private static final String OLD_IMAGE_HOST = "files.explosm.net";
    private static final String AVATAR_URL = "https://explosm.net/apple-touch-icon.png";
    private static final Gson GSON = new Gson();

    private final StripArchive<String> archive;

    /**
     * Creates a new Cyanide &amp; Happiness downloader strategy.
     */
    public CyanideAndHappinessDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            DownloaderProperties properties,
            Clock clock) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService);
        this.archive = new StripArchive<>("Cyanide & Happiness", properties.rememberArchiveFor(SOURCE_IDENTIFIER), clock, this::readArchive);
    }

    /**
     * {@inheritDoc}
     * The site gives no alt text or transcript.
     */
    @Override
    protected DownloadedStrip downloadStrip(ComicDownloadRequest request) throws Exception {
        Optional<String> imageUrl = archive.find(request.getDate());
        if (imageUrl.isEmpty()) {
            log.warn("The Cyanide & Happiness archive has no strip for {}", request.getDate());
            return null;
        }

        log.debug("Downloading Cyanide & Happiness image from {}", imageUrl.get());
        try {
            return DownloadedStrip.imageOnly(downloadImageData(imageUrl.get()));
        } catch (HttpStatusException e) {
            if (e.getStatusCode() == HttpURLConnection.HTTP_NOT_FOUND) {
                archive.forget("its image for " + request.getDate() + " is gone: " + imageUrl.get());
            }
            throw e;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading Cyanide & Happiness avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    /**
     * GETs a page of the site. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        // No size limit: the archive page is past a megabyte and grows with every strip, and Jsoup would silently cut it off
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).maxBodySize(0).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }

    /**
     * The archive's image URLs by publication date, from the data the page embeds for its own scripts.
     */
    private NavigableMap<LocalDate, String> readArchive() throws IOException {
        Element data = fetchPage(ARCHIVE_URL).selectFirst("script#__NEXT_DATA__");
        if (data == null) {
            throw new IOException("No page data on " + ARCHIVE_URL);
        }
        Map<String, Map<String, List<ArchiveEntry>>> years = Optional.ofNullable(GSON.fromJson(data.data(), PageData.class))
                .map(PageData::props)
                .map(Props::pageProps)
                .map(PageProps::comicArchiveData)
                .orElseThrow(() -> new IOException("No comic archive in the page data of " + ARCHIVE_URL));

        NavigableMap<LocalDate, String> images = new TreeMap<>();
        years.values().stream()
                .flatMap(months -> months.values().stream())
                .flatMap(List::stream)
                // Oldest first, so a later strip of the same day replaces an earlier one
                .sorted((a, b) -> a.publishAt().compareTo(b.publishAt()))
                .forEach(entry -> images.put(LocalDate.parse(entry.publishAt().substring(0, 10)), imageUrl(entry)));
        if (images.isEmpty()) {
            throw new IOException("The archive on " + ARCHIVE_URL + " lists no strips");
        }
        return images;
    }

    private static String imageUrl(ArchiveEntry entry) {
        return Optional.ofNullable(entry.fileStatic()).orElseGet(() -> oldImageUrl(entry.file()));
    }

    /**
     * An older strip's URL. Its file name may hold spaces and brackets, and sometimes a query string.
     */
    private static String oldImageUrl(String file) {
        String[] parts = file.split("\\?", 2);
        try {
            return new URI("https", OLD_IMAGE_HOST, "/comics/" + parts[0], parts.length > 1 ? parts[1] : null, null).toASCIIString();
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Unusable image file name in the archive: " + file, e);
        }
    }

    private record PageData(Props props) {
    }

    private record Props(PageProps pageProps) {
    }

    private record PageProps(Map<String, Map<String, List<ArchiveEntry>>> comicArchiveData) {
    }

    private record ArchiveEntry(String file, @SerializedName("file_static") String fileStatic, @SerializedName("publish_at") String publishAt) {
    }
}
