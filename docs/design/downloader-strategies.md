# Downloader Strategies

Interface hierarchy, strategy dispatch, and guide for adding new comic sources.

## Class Hierarchy

```mermaid
classDiagram
    class ComicDownloaderStrategy {
        <<interface>>
        +getSource() String
        +downloadAvatar(comicId, comicName, sourceIdentifier) Optional~byte[]~
    }

    class DailyComicDownloaderStrategy {
        <<interface>>
        +downloadStrip(request) ComicDownloadResult
        +releaseDelayDays() int
        +isHeldBack(date) boolean
    }

    class IndexedComicDownloaderStrategy {
        <<interface>>
        +downloadLatestStrip(comic) ComicDownloadResult
        +downloadStrip(comic, stripNumber) ComicDownloadResult
    }

    class AbstractComicDownloaderStrategy {
        <<abstract>>
        #source : String
        #webInspector : InspectorService
        #imageValidationService : ValidationService
        +downloadAvatar(comicId, comicName, sourceIdentifier) Optional~byte[]~
        +validateImage(imageData, comicName, context) ImageValidationResult
        +downloadImageData(imageUrl) byte[]
        #downloadAvatarImage(comicId, comicName, sourceIdentifier)* byte[]
    }

    class AbstractDailyDownloaderStrategy {
        <<abstract>>
        +downloadStrip(request) ComicDownloadResult
        #downloadStrip(request)* DownloadedStrip
    }

    class AbstractIndexedDownloaderStrategy {
        <<abstract>>
        +downloadLatestStrip(comic) ComicDownloadResult
        +downloadStrip(comic, stripNumber) ComicDownloadResult
        #fetchLatestStrip(comic)* IndexedStripData
        #fetchStrip(comic, stripNumber)* IndexedStripData
        #buildRequest(comic, date) ComicDownloadRequest
    }

    class GoComicsDownloaderStrategy {
        +downloadStrip(request) DownloadedStrip
        +downloadAvatarImage(...) byte[]
    }

    class ComicsKingdomDownloaderStrategy {
        +downloadStrip(request) DownloadedStrip
        +downloadAvatarImage(...) byte[]
    }

    class FreefallDownloaderStrategy {
        +fetchLatestStrip(comic) IndexedStripData
        +fetchStrip(comic, stripNumber) IndexedStripData
        +downloadAvatarImage(...) byte[]
    }

    class XkcdDownloaderStrategy {
        +fetchLatestStrip(comic) IndexedStripData
        +fetchStrip(comic, stripNumber) IndexedStripData
        +downloadAvatarImage(...) byte[]
    }

    class QuestionableContentDownloaderStrategy {
        +fetchLatestStrip(comic) IndexedStripData
        +fetchStrip(comic, stripNumber) IndexedStripData
        +downloadAvatarImage(...) byte[]
    }

    class KevinAndKellDownloaderStrategy {
        +downloadStrip(request) DownloadedStrip
        +downloadAvatarImage(...) byte[]
    }

    class PennyArcadeDownloaderStrategy {
        +downloadStrip(request) DownloadedStrip
        +downloadAvatarImage(...) byte[]
    }

    class CyanideAndHappinessDownloaderStrategy {
        +downloadStrip(request) DownloadedStrip
        +downloadAvatarImage(...) byte[]
    }

    class SmbcDownloaderStrategy {
        +downloadStrip(request) DownloadedStrip
        +downloadAvatarImage(...) byte[]
    }

    class WildeLifeDownloaderStrategy {
        +fetchLatestStrip(comic) IndexedStripData
        +fetchStrip(comic, stripNumber) IndexedStripData
        +downloadAvatarImage(...) byte[]
    }

    class GirlsWithSlingshotsDownloaderStrategy {
        +fetchLatestStrip(comic) IndexedStripData
        +fetchStrip(comic, stripNumber) IndexedStripData
        +downloadAvatarImage(...) byte[]
    }

    class CtrlAltDelDownloaderStrategy {
        +downloadStrip(request) DownloadedStrip
        +downloadAvatarImage(...) byte[]
    }

    class TheOatmealDownloaderStrategy {
        +movesTakenDates() boolean
        +publishesIrregularly() boolean
        +latestStripNumber() Optional~Integer~
    }
    class SchlockMercenaryDownloaderStrategy {
        +fetchLatestStrip(comic) IndexedStripData
        +fetchStrip(comic, stripNumber) IndexedStripData
        +downloadAvatarImage(...) byte[]
    }

    ComicDownloaderStrategy <|-- DailyComicDownloaderStrategy
    ComicDownloaderStrategy <|-- IndexedComicDownloaderStrategy
    ComicDownloaderStrategy <|.. AbstractComicDownloaderStrategy
    AbstractComicDownloaderStrategy <|-- AbstractDailyDownloaderStrategy
    AbstractComicDownloaderStrategy <|-- AbstractIndexedDownloaderStrategy
    DailyComicDownloaderStrategy <|.. AbstractDailyDownloaderStrategy
    IndexedComicDownloaderStrategy <|.. AbstractIndexedDownloaderStrategy
    AbstractDailyDownloaderStrategy <|-- GoComicsDownloaderStrategy
    AbstractDailyDownloaderStrategy <|-- ComicsKingdomDownloaderStrategy
    AbstractDailyDownloaderStrategy <|-- KevinAndKellDownloaderStrategy
    AbstractDailyDownloaderStrategy <|-- PennyArcadeDownloaderStrategy
    AbstractDailyDownloaderStrategy <|-- CyanideAndHappinessDownloaderStrategy
    AbstractDailyDownloaderStrategy <|-- SmbcDownloaderStrategy
    AbstractDailyDownloaderStrategy <|-- CtrlAltDelDownloaderStrategy
    AbstractIndexedDownloaderStrategy <|-- FreefallDownloaderStrategy
    AbstractIndexedDownloaderStrategy <|-- QuestionableContentDownloaderStrategy
    AbstractIndexedDownloaderStrategy <|-- XkcdDownloaderStrategy
    AbstractIndexedDownloaderStrategy <|-- WildeLifeDownloaderStrategy
    AbstractIndexedDownloaderStrategy <|-- GirlsWithSlingshotsDownloaderStrategy
    AbstractIndexedDownloaderStrategy <|-- SchlockMercenaryDownloaderStrategy
    AbstractIndexedDownloaderStrategy <|-- TheOatmealDownloaderStrategy
```

## Two Comic Models

Comics fall into two categories based on how they are addressed:

### Daily Comics

Date-based comics publish one strip per calendar date. The download request carries a `LocalDate` and the strategy builds a URL from it (e.g., `gocomics.com/{slug}/2026/03/22/`). Backfill walks a date range.

**Interface:** `DailyComicDownloaderStrategy`
**Sources:** GoComics, Comics Kingdom, Kevin and Kell, Penny Arcade, Cyanide & Happiness, SMBC, Ctrl+Alt+Del

### Indexed Comics

Strip-number-based comics are addressed by a sequential integer. The actual publication date is discovered from the source's response after fetching. Backfill walks a strip-number range.

**Interface:** `IndexedComicDownloaderStrategy`
**Sources:** Freefall, Questionable Content, xkcd, Wilde Life, Girls with Slingshots, Schlock Mercenary, The Oatmeal

Key differences from daily comics:

| Concern | Daily | Indexed |
|---------|-------|---------|
| Addressing | `LocalDate` | Strip number (`int`) |
| Date discovery | Known before download | Read from the page or image response after download |
| Backfill iteration | Date range | Strip-number range |
| Download method | `downloadStrip(request)` | `downloadLatestStrip(comic)` / `downloadStrip(comic, stripNumber)` |
| Result metadata | Date from request, plus any strip text | Date and strip number from page, plus any strip text |

Two optional methods cover sources that are less regular:

- `movesTakenDates()`: a strip whose date already has another strip is stored under the nearest earlier free day. By default it isn't stored. It is on for every source that can give two strips one date: Freefall, xkcd, Questionable Content, Girls with Slingshots and The Oatmeal. Schlock Mercenary and Wilde Life work their numbers out from the dates, so no two strips share one. A strip is not saved twice: it is skipped when its number is stored, or when the strip on the taken date is the same image (one copied from dev has no number until its whole archive is here)
- `latestStripNumber()`: the newest number, when it is much cheaper to learn than the strip is to download. The daily download then skips a strip it has

## Base Classes

### AbstractComicDownloaderStrategy

The root abstract class providing shared infrastructure for all strategies:

- **`downloadAvatar()`** — Template method: calls the abstract `downloadAvatarImage()`, validates the result, returns `Optional<byte[]>`.
- **`validateImage()`** — Delegates to `ValidationService` for null/empty/decode/dimension checks.
- **`downloadImageData(url)`** — HTTP GET with the timeout from `DownloaderConstants` and the source's User-Agent from `UserAgentService`. Throws `RateLimitedException` on HTTP 429.
- **`downloadImage(url)`** — the same GET, also returning the response's `Last-Modified` time, for a source whose pages carry no date.
- **`failureFor(request, what, e)`** — turns a failed download into a failed `ComicDownloadResult`: `DownloadFailure` gives the `FailureKind`, a 429 backs the source off once, and only unexpected errors log a stack trace. Both template classes use it, so daily and indexed failures read the same.
- **`DownloadedStrip`** — what every strategy returns for a strip: the image bytes and a `StripText` (comic-common) holding the transcript and alt (hover) text the source gave with it. `DownloadedStrip.imageOnly(bytes)` is a strip with no text.

#### Failure kinds

`DownloadFailure.of(exception)` is the one place an exception or HTTP status becomes a `FailureKind`. Strip downloads and catalog start detection both use it.

| Failure | `FailureKind` |
|---------|---------------|
| `RateLimitedException`, or HTTP 429 from Jsoup | `RATE_LIMITED` |
| HTTP 403 | `BLOCKED` |
| HTTP 404 or 410, or `StripUnavailableException` | `UNAVAILABLE` |
| Any other HTTP status or exception | `ERROR` |

A strip with no image, or an invalid one, is `UNAVAILABLE` too. A failed result always has a kind: `ComicDownloadResult.failure(request, message)` gives `ERROR`.

#### Strips of several images

An indexed strategy passes the images after the first as `IndexedStripData.extraImages`, each with its own alt text. They are [stored separately](../storage/comic-data.md#strips-of-several-images) and stacked in the reader. Schlock Mercenary instead joins its pieces into one image (`VerticalImageStack`), because they are rows of a single strip.

#### Strip text

`StripText` is carried unchanged from the strategy through `ComicDownloadResult.getText()`, `ComicSaveData.text()` and `AnalysisService.analyzeImage()` into the metadata sidecar's `transcript` and `altText`, and from there to GraphQL `Strip.transcript` / `Strip.altText` and the promotion endpoint's `X-Transcript` / `X-Alt-Text` headers. So a source starts supplying text by filling in `StripText` where it builds its strip, with no other changes. Blank values become null.

| Source | Transcript | Alt text |
|--------|------------|----------|
| GoComics | — | — (the page data has none) |
| Comics Kingdom | — | — (the page has none) |
| Ctrl+Alt+Del | — | — (the page has none) |
| Cyanide & Happiness | — | — (the archive has none) |
| Freefall | From the page | — |
| Girls with Slingshots | — | The image's title, unless it is just the file name |
| Kevin and Kell | — | — (only the image is fetched) |
| Penny Arcade | — | — (the page has none) |
| Questionable Content | — | — |
| Schlock Mercenary | From the page | — |
| SMBC | — | The image's title |
| The Oatmeal | — | Each image's `alt` |
| Wilde Life | — | The image's title |
| xkcd | The JSON's `transcript`, which only older strips fill | The JSON's `alt` |

### AbstractDailyDownloaderStrategy

Template method for date-based downloads:

1. Waits on `SourceThrottleService.await(source)`. Steps 1–3 run in `RateLimitRetries`, the same retry loop as `SourceThrottleService.withRetries()`.
2. Calls `downloadStrip(request)` (abstract — implemented by each source strategy), which returns a `DownloadedStrip`, or null when the source has no strip for the date.
3. On `RateLimitedException` (HTTP 429), backs off and retries from step 1 until the source's `retry.max-attempts` is used up (see [Throttling and Rate Limits](#throttling-and-rate-limits)).
4. Validates the image via `validateImage()`.
5. Returns `ComicDownloadResult.success()` (with the strip's text) or `ComicDownloadResult.failure()`. A failure carries a [`FailureKind`](#failure-kinds).

Subclasses only implement `downloadStrip()` and `downloadAvatarImage()`.

### AbstractIndexedDownloaderStrategy

Template method for strip-number-based downloads:

1. Calls `fetchLatestStrip(comic)` or `fetchStrip(comic, stripNumber)` (abstract).
2. Concrete strategies return an `IndexedStripData` record containing:
   - `byte[] imageData` — the raw image bytes
   - `LocalDate actualDate` — the date parsed from the page. Required: a strip without one is an error, never dated today
   - `int stripNumber` — the strip number
   - `StripText text` — the strip's transcript and alt text (`StripText.NONE` for none)
3. A strip with another number than the one asked for is `UNAVAILABLE`.
4. Validates the image and builds a `ComicDownloadResult` with the discovered metadata. A fetch that finds the strip but nothing to download (an interactive xkcd) throws `StripUnavailableException`, reported as `UNAVAILABLE` like a 404. Failures get the same [`FailureKind`](#failure-kinds) values as daily downloads; a 429 backs the source off once and is not retried.

Subclasses only implement `fetchLatestStrip()`, `fetchStrip()`, and `downloadAvatarImage()`.

## Throttling and Rate Limits

All outbound requests are paced per source by `SourceThrottleService`, configured under `downloader.sources.<source>.*` in `application.properties` (bound to `DownloaderProperties`).

| Property | Purpose |
|----------|---------|
| `throttle.min-delay-ms` / `throttle.max-delay-ms` | Random delay between consecutive requests to the source. `max-delay-ms=0` disables pacing. |
| `retry.max-attempts` | Total attempts per daily download when the source answers HTTP 429. Unset or `1` means no retries. |
| `retry.initial-backoff-ms` | Backoff after the first 429 when the server sends no `Retry-After`. Doubles per further attempt, plus up to 20% jitter. |
| `retry.max-backoff-ms` | Cap on any single backoff, including one requested by `Retry-After`. `0` means no cap. |
| `user-agent` | Per-source User-Agent override; otherwise `downloader.user-agent.default-value`. |
| `remember-archive-minutes` | For a source that lists all its strips on one page: how long that list is reused. Unset or `0` reads it for every strip. |

**HTTP 429 handling:**

1. `BrowserFetcher` (GoComics pages and page data) and `downloadImageData()` turn a 429 into `RateLimitedException`, carrying the `Retry-After` value (delta-seconds or HTTP-date) when the server sends one.
2. `RateLimitRetries` catches it and calls `SourceThrottleService.backOff(source, attempt, retryAfter)`. It is the only retry loop: `AbstractDailyDownloaderStrategy` runs it for strips and `SourceThrottleService.withRetries()` for catalog requests. The backoff honours `Retry-After` when present, otherwise grows exponentially.
3. `backOff()` pushes the **whole source's** next-allowed time forward, so other comics from the same source also wait rather than hitting the limit again.
4. Each 429 is logged at WARN with the URL, attempt, `Retry-After` and backoff. When attempts run out the download fails with a `Rate limited (HTTP 429)` message.

A 429 that surfaces as a Jsoup `HttpStatusException` (sources that fetch pages with `Jsoup.connect().get()`) is not retried, but still backs the source off and is reported as `RATE_LIMITED`.

Only daily sources retry; indexed sources and avatar downloads fail on the first 429. Callers that pass `failFastOnRateLimit` (the backfill) get no retries either.

**HTTP 403 handling:** a 403 is reported as `BLOCKED`, never retried, and doesn't back the source off. One 403 can be a single forbidden strip, but several in a row mean the source's firewall is refusing us, and every further request only deepens the block. So after `DownloaderConstants.BLOCKED_IN_A_ROW_TO_STOP_SOURCE` (3) blocked downloads in a row from one source, the daily download run (`StripDownloadService`) skips that source's remaining comics for the date, and the backfill and catalog start detection skip the rest until their next run (for GoComics, the backfill waits until the next day). Each logs one WARN when it stops the source. In retrieval status a 403 stays `NETWORK_ERROR` with HTTP status 403.

**Browser identity:** GoComics sits behind Cloudflare, so requests present as desktop Chrome. `downloader.user-agent.default-value` carries the Chrome UA, and `BrowserFetcher` (used by `GoComicsDownloaderStrategy` and the GoComics catalog) derives matching `Sec-Ch-Ua` client hints from the Chrome major version in that UA (omitted for non-Chrome UAs). Keep the Chrome major version current ([Chromium Dash](https://chromiumdash.appspot.com/releases)); a stale browser version is a bot signal. Bump `UserAgentService.FALLBACK_USER_AGENT` at the same time. `Accept-Encoding` omits `zstd`, since only gzip and Brotli are decoded.

**GoComics archive depth:** without a subscription GoComics serves only the last 14 days (today and the 13 before), checked 2026-12-22. An older date page loads but holds no strip for that date, so `batch.comic-backfill.sources.gocomics.max-days-back` is 13 and its [backfill strategy](batch-jobs.md#backfill-strategies) looks no further. With a subscription, `GoComicsSource.archiveAvailable()` could return true and chosen comics get their full archive.

**GoComics page data:** GoComics is a Next.js site. Since October 2026 its firewall (Bunny Shield) has answered full page loads of strip pages from our IP with 403, while still serving the React Server Components payload the site's router fetches when a reader clicks through to a date. `GoComicsDownloaderStrategy` therefore never loads the HTML page. `BrowserFetcher.fetchNextJsFlight()` requests `https://www.gocomics.com/<slug>/<yyyy>/<MM>/<dd>` with `RSC: 1`, `Next-Url: /<slug>` and the `_rsc` cache-busting parameter the router would send (SHA-256 of `0,0,0,<next-url>`, first 12 bytes, base64url; the server doesn't check it). The payload (`text/x-component`, about 350 KB) holds several `"comic":{...}` objects: the page's strip and related strips from other dates. The strategy takes the image `url` of the one whose `date` is the requested date; none means no strip that day (`UNAVAILABLE`). Start detection reads `firstDate` from the comic page's RSC payload the same way (see [Comic Sources and Their Catalogs](source-catalog.md)). Avatars and catalog details still come from the `/<slug>/about` HTML page, and the catalog from `/comics/a-to-z`, which the firewall allows. The firewall also lets a full page load through when the URL carries `_rsc`, so the Sources page links each GoComics comic to `/<slug>?_rsc=<value>` (`GoComicsSource.comicPageUrl`).

## Strategy Dispatch

`ComicDownloaderFacade` maintains a `ConcurrentHashMap<String, ComicDownloaderStrategy>` of registered strategies. `SourceRegistry` fills it at startup: it collects every `ComicSource` bean and registers each one's `downloader()` under its `id()` (see [Comic Sources and Their Catalogs](source-catalog.md)).

The facade routes requests based on strategy type:

```mermaid
flowchart TD
    A[ComicDownloaderFacade.downloadStrip] --> B{Strategy type?}
    B -->|DailyComicDownloaderStrategy| C[strategy.downloadStrip request]
    B -->|IndexedComicDownloaderStrategy| D[strategy.downloadLatestStrip comic]
    B -->|Unknown| E[Return failure]
    C --> F[Record success/failure]
    D --> F
    E --> F
```

Every download is recorded in the retrieval status the same way, whether the strategy returned a result, threw, or didn't exist.

Additional facade methods for indexed comics:

- **`downloadLatestStrip(comic)`** — Looks up the indexed strategy, downloads the latest strip, records the result.
- **`downloadStrip(comic, stripNumber)`** — Downloads a specific strip by number.
- **`isIndexedSource(source)`** — Returns `true` if the registered strategy implements `IndexedComicDownloaderStrategy`.

## Registered Strategies

| Source identifier | Strategy class | Comic model | Scraping method | Image extraction |
|-------------------|----------------|-------------|-----------------|------------------|
| `gocomics` | `GoComicsDownloaderStrategy` | Daily | Jsoup (`BrowserFetcher`) | The date's strip object in the page's RSC payload |
| `comicskingdom` | `ComicsKingdomDownloaderStrategy` | Daily | Jsoup | `og:image` meta tags (2nd for hi-res) |
| `freefall` | `FreefallDownloaderStrategy` | Indexed | Jsoup | `<img>` tag matching strip number |
| `xkcd` | `XkcdDownloaderStrategy` | Indexed | JSON API (via Jsoup) | `img` in `info.0.json` |
| `kevinandkell` | `KevinAndKellDownloaderStrategy` | Daily | Plain HTTP | Image URL built from the date |
| `questionablecontent` | `QuestionableContentDownloaderStrategy` | Indexed | Jsoup | `img#strip` on the strip's page |
| `pennyarcade` | `PennyArcadeDownloaderStrategy` | Daily | Jsoup | `og:image` on the date's page |
| `cyanideandhappiness` | `CyanideAndHappinessDownloaderStrategy` | Daily | Jsoup | Image file named by the archive on `/comics` |
| `smbc` | `SmbcDownloaderStrategy` | Daily | Jsoup | `img#cc-comic` on the page the archive names |
| `wildelife` | `WildeLifeDownloaderStrategy` | Indexed | Jsoup | `img#cc-comic` on the page the archive names |
| `girlswithslingshots` | `GirlsWithSlingshotsDownloaderStrategy` | Indexed | Jsoup | `img#cc-comic` on the strip's page |
| `ctrlaltdel` | `CtrlAltDelDownloaderStrategy` | Daily | Jsoup | The page's `/comic-image/` image |
| `schlockmercenary` | `SchlockMercenaryDownloaderStrategy` | Indexed | Jsoup | The images in the date page's strip block, stacked |
| `theoatmeal` | `TheOatmealDownloaderStrategy` | Indexed | Jsoup | The `/theoatmeal-img/comics/` images on the comic's page |

### FreefallDownloaderStrategy Details

Freefall is the first indexed comic source. Notable implementation details:

- **URL scheme:** `https://freefall.purrsia.com/ff{folder}/fc{NNNNN}.htm` (color) or `fv{NNNNN}.htm` (grayscale), where `folder = ((stripNumber - 1) / 100 + 1) * 100`.
- **Image URL:** the `<img>` whose `src` contains the strip number, resolved against the page's location (`absUrl`), so it keeps the scheme and host the page was served from. Image downloads don't follow redirects to another scheme; a 3xx names its `Location` in the error.
- **Color preference:** Reads from `BackfillConfigurationService` to determine whether to fetch color (`fc`) or grayscale (`fv`) strips. Falls back to the alternate format on HTTP error.
- **Date discovery:** Parsed from the `<title>` tag (`"Freefall NNNN Month DD, YYYY"`) or from HTML comment nodes for older strips. Some titles lack the comma. A date that can't be read (#3018: "Setember 13, 2017") is taken halfway between the dates of the strips before and after, which costs two more pages; if they don't tell, the strip fails. The newest strip has no later one, so it fails until there is.
- **Two on one date:** a few strips carry the date of the one before them (#4325 and #4326), so `movesTakenDates()` is on.
- **Wrong numbers:** the page of #2840 is titled as #2841, so the title's number counts only for the latest strip.
- **Transcript extraction:** Parses text after a `"TRANSCRIPT"` heading in the page, if present.

### KevinAndKellDownloaderStrategy Details

- **Image URL:** `https://www.kevinandkell.com/{yyyy}/strips/kk{yyyyMMdd}.jpg`. No page is read, so a strip costs one request.
- **Gaps:** a date with no strip answers HTTP 404, so `UNAVAILABLE`.
- **Pacing:** 10–12 s, for the `Crawl-delay: 10` in the site's robots.txt.
- **Avatar:** the site's 32×32 icon (`/images/favicon.png`); it has no larger square art.

### QuestionableContentDownloaderStrategy Details

- **Pages:** the front page for the latest strip, `/view.php?comic={n}` for strip `n`. `img#strip` gives the image (`/comics/{n}.png`, sometimes `.jpg`), and the file name the strip number.
- **Date:** no page carries one, so it is the image's `Last-Modified` time in `batch.timezone`. A response without the header is an error, never dated today. A strip the site uploads again gets the later date. Several can be uploaded on one day, so `movesTakenDates()` is on.
- **First strip:** #79, set when the comic is added. Strips #1–78 were uploaded together and all carry 2004-01-30.
- **Avatar:** the site's 180×180 touch icon.

### PennyArcadeDownloaderStrategy Details

- **Page:** `https://www.penny-arcade.com/comic/{yyyy}/{MM}/{dd}` redirects (303) to `/comic/{yyyy}/{MM}/{dd}/{slug}`, so no slug lookup is needed. A date with no strip answers HTTP 404, so `UNAVAILABLE`.
- **Image:** the page's `og:image`, which is the whole strip. Its `<img>` tags are single panels and an unrelated old strip, so they are never used.
- **Guards:** the page is `UNAVAILABLE` unless its final URL starts with the requested date's URL (a redirect elsewhere would store that strip under the wrong date), and unless `og:image` has `/comics/` in it (a page without a strip names the site logo).
- **Schedule:** Monday, Wednesday and Friday, from 1998-11-18. A comic added from the catalog gets those publication days.
- **Avatar:** one of the site's 400×400 character avatars; its icon is only 16×16.

### CyanideAndHappinessDownloaderStrategy Details

- **Archive:** strip pages are named by title, but `https://explosm.net/comics` embeds the whole archive (`__NEXT_DATA__`, `comicArchiveData`): each strip's publication time and image. The page is over 1 MB, so it is read without Jsoup's size limit and reused for `remember-archive-minutes`. A date newer than the newest listed is always read again.
- **Image:** `file_static` (the current image host), else `file` under `https://files.explosm.net/comics/`, percent-encoded.
- **Same day:** a date with two strips gets the later one. A few early entries are Flash animations, which fail image validation (`UNAVAILABLE`).
- **First strip:** 2005-01-26.
- **Avatar:** the site's 180×180 touch icon.

### ComicControl Sites (SMBC, Wilde Life)

Both sites run on the ComicControl CMS, and `ComicControlPages` reads their pages.

- **Archive:** `{site}/comic/archive` lists every strip's date and page, as strip pages are not all addressed by date. It is reused for `remember-archive-minutes`; a list with no strips is an error.
- **Image:** `img#cc-comic`; its `title` is the hover text, stored as alt text.
- **Guard:** the page's "Posted" date must be the listed date, else nothing is stored (`UNAVAILABLE`) and the remembered archive is dropped. A page without the image or the date is an error.
- **Same day:** a date with several pages gets the last one.

#### SmbcDownloaderStrategy Details

- **Addressing:** by date. The site answers its archive page with HTTP 500 and the whole list, so 500 is accepted there.
- **First strip:** 2002-09-05.
- **Avatar:** the site's mobile logo.
- SMBC's bonus panel is not downloaded.

#### WildeLifeDownloaderStrategy Details

- **Numbering:** the comic has changed its publication days several times (mostly Sunday, Tuesday and Thursday in 2015–2018), so it is indexed: strip `n` is the `n`th date in the archive. A date the site adds or removes in the past shifts the numbers after it.
- **Launch pages:** three days in 2014 carry 43 pages between them, and only one per date is stored.
- **First strip:** number 1 (2014-08-09).
- **Avatar:** the site's logo.

### GirlsWithSlingshotsDownloaderStrategy Details

- **Run:** the original strips, 1 (2004-09-29) to 2008 (2015-03-12). The site has since been posting them again under other addresses (`gws-chaser-…`, `gws-hair-of-the-dog-…`); those are not downloaded. The latest strip is always 2008.
- **Pages:** `/comic/gws{n}` or `/comic/gws-{n}`, with no rule for which, so the second is tried when the first has no strip. An unused address is an empty page with HTTP 200. A few strips may be at other addresses, and are `UNAVAILABLE`.
- **Date:** the page's "Posted" date. A few dates have two strips, so `movesTakenDates()` is on: the one stored second goes to the nearest earlier free day.
- **Text:** `img#cc-comic`'s `title` as alt text, except where it only names the file (`GWS500`).
- **Avatar:** the site's header logo.

### CtrlAltDelDownloaderStrategy Details

- **Early access:** patrons get each strip months before it is free (126 to 186 days in December 2026). Only strips the site marks `unlocked` are downloaded; a locked one is `UNAVAILABLE` without its page being requested. A strip is filed under the date the site shows for it, not the day it was freed.
- **Release delay:** `releaseDelayDays()` is 190, so the daily download doesn't ask for newer dates and the health report doesn't expect them. The backfill fetches freed strips: its `recent-days` (210) covers the delay, so all of it is looked at. Before picking a date within the delay the backfill asks `isHeldBack()`, which reads the month's list, and passes over locked strips: they use up no run and are never given up.
- **Archive:** `/comic/?comic_month=yyyyMM` lists a month's strips with their date, page and lock state. Each month is reused for `remember-archive-minutes`.
- **Image:** the page's `/comic-image/` image. The page's shown date must be the requested one.
- **Schedule:** Monday, Wednesday and Friday, from 2002-10-23. Strips on other days (some Saturdays in the early years) are skipped.
- **Avatar:** the site's touch icon.

### SchlockMercenaryDownloaderStrategy Details

- **Numbering:** the comic ran every day from 2000-06-12 to 2020-07-24, so strip `n` is the `n`th day (1 to 7348). It is indexed rather than dated because it has ended: a dated comic's backfill reaches back from today and would take the years since 2020 for a history horizon. The site's own `/strip/{n}/` image paths drift from the day count and aren't used.
- **Page:** `https://www.schlockmercenary.com/{yyyy-MM-dd}`; only the images in `#strip-{date}` are taken, so a page showing another day is `UNAVAILABLE`.
- **Images:** a day is one to four images (mostly Sundays), stacked top to bottom into one PNG by `VerticalImageStack`.
- **Transcript:** the page's `.transcript` paragraphs, one per line.
- **Avatar:** the 180×180 touch icon named by the home page.

### TheOatmealDownloaderStrategy Details

- **Numbering:** the site has neither numbers nor dates. Its list (`/c2index/page:{n}`, 15 pages in December 2026, newest first) is numbered from the oldest, 1, and the names are kept in [`theoatmeal-comics.json`](../storage/operational-state.md#8-theoatmeal-comicsjson). New comics are added at the end, so one taken off the site leaves the other numbers alone. A daily check reads the list only up to a comic it knows, usually one page.
- **Images:** every `/theoatmeal-img/comics/` image on `/comics/{name}`, 1 to 47 in the comics sampled, stored as a strip of several images. An interactive comic without any is `UNAVAILABLE`.
- **Date:** the first image's `Last-Modified`. Comics uploaded together share it, so `movesTakenDates()` is on. New ones come months apart, so `publishesIrregularly()` keeps it out of **No new strips**. Some were uploaded again later (`america` is stamped 2021), and appear later in the reader than they were published.
- **Avatar:** the 180×180 touch icon.

### XkcdDownloaderStrategy Details

- **API:** `https://xkcd.com/info.0.json` for the latest strip, `https://xkcd.com/{n}/info.0.json` for strip `n`. Each gives `num`, `year`/`month`/`day`, `img`, `safe_title`, `alt` and `transcript`.
- **Date:** built from the JSON's `year`, `month` and `day`. The first strips share 2006-01-01, so `movesTakenDates()` is on.
- **Text:** the hover caption (`alt`) is the strip's alt text, and `transcript` its transcript where the JSON has one (only older strips do). Strips saved before alt text existed had `alt` in the transcript; `ImageMetadataBackfillJob` moves it.
- **Gaps:** strip 404 doesn't exist (the API answers HTTP 404, so `UNAVAILABLE`). Interactive strips (#1608, #1663, …) give the bare image directory as `img`, so they throw `StripUnavailableException`.
- **Avatar:** the logo on the home page (`img[alt*=logo]`); its file name is a content hash, so it isn't hard-coded.

## Adding a New Source

A source is a downloader strategy plus one `ComicSource` bean. `SourceRegistry` picks the bean up, registers its downloader, and adds the source to the batch jobs' `source` parameter, comic validation and the Sources page. No other wiring is needed. List it in [Supported Sources](../sources.md) too.

### Daily Comic Source

1. Create a class extending `AbstractDailyDownloaderStrategy`.
2. Implement `downloadStrip(ComicDownloadRequest request)` — fetch the page and return a `DownloadedStrip`: the image bytes, plus a `StripText` if the page has a transcript or alt text (`DownloadedStrip.imageOnly(bytes)` otherwise). Return null when there's no strip for the date.
3. Implement `downloadAvatarImage(int comicId, String comicName, String sourceIdentifier)` — fetch the avatar image.
4. Annotate with `@Component` and inject dependencies.
5. Add a `@Component` implementing `ComicSource` (`engine.source`). For a site with one comic, extend `SingleComicSource` and pass it the id, name, author, site URL and first strip; nothing else is needed (see `FreefallSource`). Otherwise it returns the strategy from `downloader()`, the downloader's name fallback from `identifierFor()`, and its image hosts. Implement `catalog()` and `startDetector()` if the source lists its comics or says where they start, pacing every request through `SourceThrottleService.withRetries`.
6. Add `downloader.sources.<id>.*` throttle and retry settings, and `downloader.sources.<id>-assets.*` if catalog thumbnails come from a separate image host.

### Indexed Comic Source

1. Create a class extending `AbstractIndexedDownloaderStrategy`.
2. Implement `fetchLatestStrip(Comic comic)` — fetch the latest strip page, parse it, return `IndexedStripData` (with a `StripText` if the page has a transcript or alt text).
3. Implement `fetchStrip(Comic comic, int stripNumber)` — fetch a specific strip by number, return `IndexedStripData`.
4. Implement `downloadAvatarImage(int comicId, String comicName, String sourceIdentifier)` — fetch the avatar image.
5. Annotate with `@Component` and inject dependencies.
6. Add a `ComicSource` as for a daily source.
7. Add `batch.comic-backfill.sources.<id>.*` settings if the defaults don't suit it. `full-archive=true` fetches the whole archive of a source with one comic. The first strip number comes from the comic's `firstStripNumber`.

### Backfill Support

`ComicBackfillJob` and `ArchiveBackfillJob` handle both comic models, by the comic's [backfill strategy](batch-jobs.md#backfill-strategies):

- **Daily comics:** Iterates a date range, calls `downloadStrip()` for each date.
- **Indexed comics:** Iterates a strip-number range, calls `downloadStrip()` for each number. The actual date is discovered per-strip and used when saving.

Per-source limits (strips per run and per day, days back, full archive, colour preference) come from `batch.comic-backfill.sources.<id>.*`, bound to `BackfillSourceConfig`.
