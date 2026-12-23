package org.stapledon.engine.downloader;

import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.stapledon.common.dto.Comic;
import org.stapledon.common.dto.ComicDownloadResult.FailureKind;
import org.stapledon.common.dto.StripText;
import org.stapledon.common.infrastructure.web.InspectorService;
import org.stapledon.common.infrastructure.web.UserAgentService;
import org.stapledon.common.service.ValidationService;
import org.stapledon.engine.batch.BackfillConfigurationService;

/**
 * Strategy implementation for downloading comics from Freefall (freefall.purrsia.com).
 * Freefall uses sequential strip numbers rather than date-based URLs.
 */
@Slf4j
@ToString(callSuper = true)
@Component
public class FreefallDownloaderStrategy extends AbstractIndexedDownloaderStrategy {

    public static final String SOURCE_IDENTIFIER = "freefall";
    static final String BASE_URL = "https://freefall.purrsia.com";
    private static final String AVATAR_URL = BASE_URL + "/fflogo.gif";

    private static final Pattern TITLE_PATTERN = Pattern.compile("Freefall\\s+(\\d+)(?:\\s+(.+))?");
    /** Some titles lack the comma. */
    private static final DateTimeFormatter TITLE_DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d[,] yyyy", Locale.ENGLISH);

    private final BackfillConfigurationService backfillConfig;

    /**
     * Creates a new Freefall downloader strategy.
     */
    public FreefallDownloaderStrategy(InspectorService webInspector,
            ValidationService imageValidationService,
            UserAgentService userAgentService,
            SourceThrottleService throttleService,
            BackfillConfigurationService backfillConfig,
            Clock clock) {
        super(SOURCE_IDENTIFIER, webInspector, imageValidationService, userAgentService, throttleService, clock);
        this.backfillConfig = backfillConfig;
    }

    /**
     * {@inheritDoc}
     * The site gives some strips the date of the one before or after them.
     */
    @Override
    public boolean movesTakenDates() {
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected IndexedStripData fetchLatestStrip(Comic comic) throws Exception {
        String url = BASE_URL + "/default.htm";
        log.info("Fetching latest Freefall strip from {}", url);

        Document doc = fetchPage(url);
        int stripNumber = parseTitleTag(doc.title())
                .orElseThrow(() -> new IllegalStateException("Could not parse Freefall title: " + doc.title()))
                .stripNumber();
        // There is no later strip to date it by: once there is, the backfill fetches this one
        LocalDate date = dateOf(doc).orElseThrow(() -> new IllegalStateException(noDate(stripNumber, doc)));
        return readStrip(doc, stripNumber, date);
    }

    /**
     * {@inheritDoc}
     * Some pages carry another strip's number in their title, so only the number asked for counts.
     */
    @Override
    protected IndexedStripData fetchStrip(Comic comic, int stripNumber) throws Exception {
        Document doc = fetchStripPage(stripNumber);
        Optional<LocalDate> date = dateOf(doc);
        return readStrip(doc, stripNumber, date.isPresent() ? date.get() : dateBetweenNeighbours(stripNumber, doc));
    }

    private Document fetchStripPage(int stripNumber) throws IOException {
        boolean preferColor = backfillConfig.getPreferColorForSource(SOURCE_IDENTIFIER);

        String primaryUrl;
        String fallbackUrl;
        if (preferColor) {
            primaryUrl = buildStripPageUrl(stripNumber);
            fallbackUrl = buildGrayscaleStripPageUrl(stripNumber);
        } else {
            primaryUrl = buildGrayscaleStripPageUrl(stripNumber);
            fallbackUrl = buildStripPageUrl(stripNumber);
        }

        log.info("Fetching Freefall strip #{} from {} (preferColor={})", stripNumber, primaryUrl, preferColor);

        try {
            return fetchPage(primaryUrl);
        } catch (HttpStatusException e) {
            if (e.getStatusCode() == RateLimitedException.HTTP_TOO_MANY_REQUESTS) {
                // Rate limited, not missing: trying the other page would just be another request to a source that asked us to slow down
                throw e;
            }
            log.debug("Primary page not found ({}), trying fallback: {}", primaryUrl, fallbackUrl);
            try {
                return fetchPage(fallbackUrl);
            } catch (HttpStatusException e2) {
                log.warn("Both color and grayscale pages failed for strip #{}: {} (HTTP {}) and {} (HTTP {})", stripNumber,
                        primaryUrl, e.getStatusCode(), fallbackUrl, e2.getStatusCode());
                throw e2;
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected byte[] downloadAvatarImage(int comicId, String comicName, String sourceIdentifier) throws Exception {
        log.debug("Downloading Freefall avatar from {}", AVATAR_URL);
        return downloadImageData(AVATAR_URL);
    }

    /**
     * GETs a page of the site. Non-2xx answers throw Jsoup's {@code HttpStatusException}, so the base class classifies them.
     */
    Document fetchPage(String url) throws IOException {
        return getPage(Jsoup.connect(url)
                .userAgent(userAgentService.getUserAgent(SOURCE_IDENTIFIER)).timeout(DownloaderConstants.DEFAULT_TIMEOUT));
    }

    private IndexedStripData readStrip(Document doc, int stripNumber, LocalDate date) throws IOException {
        String imageUrl = Optional.ofNullable(extractImageUrl(doc, stripNumber))
                .orElseThrow(() -> new IllegalStateException("Could not find image for strip #" + stripNumber));
        log.debug("Downloading image from {}", imageUrl);
        return new IndexedStripData(downloadImageData(imageUrl), date, stripNumber, StripText.ofTranscript(parseTranscript(doc)));
    }

    /**
     * The date a page gives its strip, in the title or, on old pages, in a comment.
     */
    private Optional<LocalDate> dateOf(Document doc) {
        return parseTitleTag(doc.title())
                .map(TitleParseResult::date)
                .or(() -> Optional.ofNullable(parseDateFromComment(doc)));
    }

    /**
     * Halfway between the dates of the strips before and after, for a strip whose own date can't be read. Fails when they don't tell.
     */
    private LocalDate dateBetweenNeighbours(int stripNumber, Document doc) throws IOException {
        Optional<LocalDate> before = dateOfNeighbour(stripNumber - 1);
        Optional<LocalDate> after = before.isPresent() ? dateOfNeighbour(stripNumber + 1) : Optional.empty();
        LocalDate between = before.flatMap(from -> after.filter(to -> !to.isBefore(from)).map(to -> from.plusDays(ChronoUnit.DAYS.between(from, to) / 2)))
                .orElseThrow(() -> new IllegalStateException(noDate(stripNumber, doc) + ", and the strips around it don't tell"));
        log.info("Freefall strip #{} has no readable date (title \"{}\"); dated {} by the strips around it", stripNumber, doc.title(), between);
        return between;
    }

    /**
     * Empty when there is no such strip, or its date can't be read either. A refusal by the site is thrown on.
     */
    private Optional<LocalDate> dateOfNeighbour(int stripNumber) throws IOException {
        throttleService.await(SOURCE_IDENTIFIER);
        try {
            return dateOf(fetchStripPage(stripNumber));
        } catch (HttpStatusException e) {
            if (DownloadFailure.of(e).kind() == FailureKind.UNAVAILABLE) {
                return Optional.empty();
            }
            throw e;
        }
    }

    private static String noDate(int stripNumber, Document doc) {
        return "No readable date for strip #" + stripNumber + " (title \"" + doc.title() + "\")";
    }

    /**
     * Parses the Freefall title tag to extract strip number and optional date.
     * Title format: "Freefall 04350 March 18, 2026" (modern) or "Freefall 00001" (old)
     */
    Optional<TitleParseResult> parseTitleTag(String title) {
        if (title == null || title.isBlank()) {
            return Optional.empty();
        }

        Matcher matcher = TITLE_PATTERN.matcher(title.trim());
        if (!matcher.matches()) {
            return Optional.empty();
        }

        int stripNumber = Integer.parseInt(matcher.group(1));
        LocalDate date = null;

        if (matcher.group(2) != null) {
            try {
                date = LocalDate.parse(matcher.group(2).trim(), TITLE_DATE_FORMAT);
            } catch (DateTimeParseException e) {
                log.debug("Could not parse date from title: {}", matcher.group(2));
            }
        }

        return Optional.of(new TitleParseResult(stripNumber, date));
    }

    /**
     * For old strips, extracts the date from an HTML comment like {@code <!- April 9, 1998 ->}.
     */
    LocalDate parseDateFromComment(Document doc) {
        return findDateInCommentNodes(doc.body());
    }

    /**
     * Recursively walks the DOM tree to find Comment nodes containing parseable dates.
     */
    private LocalDate findDateInCommentNodes(Node parent) {
        if (parent == null) {
            return null;
        }

        for (Node node : parent.childNodes()) {
            switch (node) {
                case org.jsoup.nodes.Comment comment -> {
                    // Strip leading/trailing dashes that Jsoup may add
                    String commentText = comment.getData().trim().replaceAll("^-+\\s*", "").replaceAll("\\s*-+$", "");
                    try {
                        return LocalDate.parse(commentText.trim(), TITLE_DATE_FORMAT);
                    } catch (DateTimeParseException _) {
                        // Not a date comment, continue
                    }
                }
                case Element element -> {
                    LocalDate found = findDateInCommentNodes(element);
                    if (found != null) {
                        return found;
                    }
                }
                default -> {
                    // Text and other nodes cannot hold the date comment
                }
            }
        }

        return null;
    }

    /**
     * Extracts transcript text from the page.
     * Freefall transcripts appear after a {@code <FONT SIZE=+1>TRANSCRIPT</FONT>} heading.
     */
    String parseTranscript(Document doc) {
        // Look for the transcript section
        for (Element font : doc.select("font")) {
            if ("TRANSCRIPT".equalsIgnoreCase(font.text().trim())) {
                // The font element and transcript text are siblings inside the same parent
                Element parent = font.parent();
                if (parent == null) {
                    continue;
                }

                StringBuilder transcript = new StringBuilder();
                boolean foundTranscript = false;

                for (Node node : parent.childNodes()) {
                    // Skip nodes until we find the TRANSCRIPT font element
                    if (!foundTranscript) {
                        if (node instanceof Element el
                                && "font".equalsIgnoreCase(el.tagName())
                                && "TRANSCRIPT".equalsIgnoreCase(el.text().trim())) {
                            foundTranscript = true;
                        }
                        continue;
                    }

                    // Collect text from text nodes after the transcript heading
                    if (node instanceof TextNode textNode) {
                        String text = textNode.text().trim();
                        if (!text.isEmpty()) {
                            if (!transcript.isEmpty()) {
                                transcript.append("\n");
                            }
                            transcript.append(text);
                        }
                    } else if (node instanceof Element element
                            && !"br".equalsIgnoreCase(element.tagName())) {
                        String text = element.text().trim();
                        if (!text.isEmpty()) {
                            if (!transcript.isEmpty()) {
                                transcript.append("\n");
                            }
                            transcript.append(text);
                        }
                    }
                }

                String result = transcript.toString().trim();
                return result.isEmpty() ? null : result;
            }
        }

        return null;
    }

    /**
     * Builds the URL for a color strip page.
     * Formula: /ff{folder}/fc{NNNNN}.htm
     */
    String buildStripPageUrl(int stripNumber) {
        int folder = calculateFolderNumber(stripNumber);
        String padded = String.format("%05d", stripNumber);
        return String.format("%s/ff%d/fc%s.htm", BASE_URL, folder, padded);
    }

    /**
     * Builds the URL for a grayscale strip page (for older strips).
     * Formula: /ff{folder}/fv{NNNNN}.htm
     */
    private String buildGrayscaleStripPageUrl(int stripNumber) {
        int folder = calculateFolderNumber(stripNumber);
        String padded = String.format("%05d", stripNumber);
        return String.format("%s/ff%d/fv%s.htm", BASE_URL, folder, padded);
    }

    /**
     * Calculates the folder number for a given strip number.
     * Formula: ((stripNumber - 1) / 100 + 1) * 100
     */
    int calculateFolderNumber(int stripNumber) {
        return ((stripNumber - 1) / 100 + 1) * 100;
    }

    /**
     * Extracts the absolute image URL from the document for the given strip number.
     * Looks for an img tag whose src contains the padded strip number, and resolves it against the page's location,
     * so the scheme and host are the ones the page was actually served from. Returns null when no image matches or the
     * document has no location to resolve against.
     */
    String extractImageUrl(Document doc, int stripNumber) {
        String padded = String.format("%05d", stripNumber);

        // Safe to interpolate: padded is always numeric from String.format("%05d", stripNumber)
        Element img = doc.selectFirst("img[src*=" + padded + "]");
        if (img != null) {
            return absoluteOrNull(img);
        }

        // Try without padding
        String unpadded = String.valueOf(stripNumber);
        img = doc.selectFirst("img[src*=" + unpadded + "]");
        if (img != null) {
            return absoluteOrNull(img);
        }

        return null;
    }

    private static String absoluteOrNull(Element img) {
        String url = img.absUrl("src");
        return url.isEmpty() ? null : url;
    }

    /**
     * Result of parsing a Freefall title tag.
     */
    record TitleParseResult(int stripNumber, LocalDate date) {
    }
}
