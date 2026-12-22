# Comic Engine Coding Standards

The download and processing engine. Owns scrapers, Spring Batch jobs, the image pipeline, and the comic storage layer. Defers to [@~/comic-api/CLAUDE.md](../comic-api/CLAUDE.md) for cross-cutting Java standards (imports, formatting, Gson, time handling, Lombok).

## Module Layout

| Package | Purpose |
|---------|---------|
| `engine.downloader` | `*DownloaderStrategy` per source (GoComics, ComicsKingdom, Freefall, xkcd, Kevin and Kell, Questionable Content, Penny Arcade, Cyanide & Happiness, SMBC, Wilde Life, Girls with Slingshots, Ctrl+Alt+Del, Schlock Mercenary) plus `ComicDownloaderFacade` and `SourceThrottleService` |
| `engine.batch` | Spring Batch jobs — `*JobConfig` per job under `engine.batch.config/` |
| `engine.validation` | Image validation, dedup, metadata backfill |
| `engine.analysis` | Color/grayscale detection |
| `engine.storage` | `FileSystemComicStorageFacade` and supporting classes |
| `engine.management` | `ComicRecordService` (the comics, `comics.json`), `StripDownloadService`, `StripQueryService`, `ComicAvatarService`, plus `StripRetryService`. Inject the one you need |
| `engine.source` | `ComicSource` per source, `SourceRegistry`, source catalogs (`source-catalog.json`): refresh, details, thumbnails, start detection; comic validation |
| `engine.health` | Custom health indicators |

## Downloader Strategy Pattern

- A source is a downloader strategy plus one `ComicSource` bean (`engine.source`); `SourceRegistry` registers it everywhere. The site of a single comic extends `SingleComicSource`. See [@~/docs/design/source-catalog.md](../docs/design/source-catalog.md).
- Daily-strip sources extend `AbstractDailyDownloaderStrategy`. Indexed/archive-walk sources extend `AbstractIndexedDownloaderStrategy`. New sources should extend one of these — never `AbstractComicDownloaderStrategy` directly unless implementing a fundamentally different access pattern.
- All production strategies (GoComics, ComicsKingdom, Freefall, xkcd, Kevin and Kell, Questionable Content, Penny Arcade, Cyanide & Happiness, SMBC, Wilde Life, Girls with Slingshots, Ctrl+Alt+Del, Schlock Mercenary) use Jsoup or a plain HTTP image request; xkcd reads its JSON API through Jsoup too. GoComics sits behind a bot-protecting CDN, so its pages are fetched with `BrowserFetcher`, which sends desktop-Chrome headers with `Sec-Ch-Ua` client hints derived from the configured UA. GoComics strips come from the date page's Next.js RSC payload (`BrowserFetcher.fetchNextJsFlight()`), never the HTML page, which its firewall refuses with 403 from our IP. See [GoComics page data](../docs/design/downloader-strategies.md#throttling-and-rate-limits).
- Throttling is mandatory. Pace each request via `SourceThrottleService` using the `downloader.sources.<source>.throttle.min-delay-ms`/`max-delay-ms` properties. GoComics in particular needs aggressive jitter (8–20 s) to stay under Cloudflare's bot threshold.
- HTTP 429 handling: throw `RateLimitedException` (see `downloadImageData()` and `BrowserFetcher`); outside a strategy, wrap the request in `SourceThrottleService.withRetries()`. Both `withRetries()` and `AbstractDailyDownloaderStrategy` retry through `RateLimitRetries`, the only retry loop, and back off with `SourceThrottleService.backOff()`, which honours `Retry-After` and pauses the whole source. Configure with `downloader.sources.<source>.retry.max-attempts` / `initial-backoff-ms` / `max-backoff-ms`; unset means no retries.
- `DownloadFailure.of(e)` is the one place an exception becomes a `FailureKind`; use it rather than checking statuses.
- The global `downloader.user-agent.default-value` applies unless `downloader.sources.<source>.user-agent` overrides it. Keep its Chrome major version current, and bump `UserAgentService.FALLBACK_USER_AGENT` at the same time.
- Details: [@~/docs/design/downloader-strategies.md](../docs/design/downloader-strategies.md#throttling-and-rate-limits).

## Spring Batch 6 Conventions

- One job per `@Configuration` class under `engine.batch.config/`. Naming: `<Purpose>JobConfig.java`.
- Use chunk-based steps with explicit `chunk-size`, `max-consecutive-failures`, and per-source overrides where applicable (see `ComicBackfillJobConfig`).
- A job that should run several times a day uses `DailyJobScheduler.setMultipleRunsPerDay(true)`, and `setPrecondition(...)` to skip runs with nothing to do (see `ComicBackfillJobConfig`). Keep preconditions local-only: no web requests.
- Backfill downloads pass `failFastOnRateLimit=true`: a 429 returns `FailureKind.RATE_LIMITED` at once instead of retrying. Indexed `downloadStrip()` never retries and reports a 429 the same way. An HTTP 403 is `FailureKind.BLOCKED`, never retried; `DownloaderConstants.BLOCKED_IN_A_ROW_TO_STOP_SOURCE` of them in a row stop the source for the rest of a download, backfill, start detection or details run. An HTTP 404/410 is `FailureKind.UNAVAILABLE`. Classify outcomes with `ComicDownloadResult.getFailureKind()` / `getSaveOutcome()`, not by parsing error messages.
- Schedule by giving the job a `DailyJobScheduler` bean built from `batch.<job>.cron`: `SchedulerTriggers` registers a trigger for each one, so `batch.<job>.enabled=false` takes one job off without affecting the others. Don't add `@Scheduled` methods. Jobs auto-run is disabled (`spring.batch.job.enabled=false`).
- Use modern `JobOperator.start(Job, JobParameters)` — never the deprecated `JobLauncher`/`SimpleJobLauncher`.
- Execution tracking lands in `${comics.cache.location}/batch-executions.json` through the `JsonBatchExecutionTracker` listener; `BatchExecutionHistory` owns the file and the execution ids. Don't bypass them.
- New job? Follow [@~/docs/design/adding-batch-jobs.md](../docs/design/adding-batch-jobs.md).

## Image Pipeline

Three layers, in order. Don't skip steps:
1. `ImageValidationService` — size, decode, dimensions
2. `DuplicateImageValidationService` — perceptual + cryptographic hashing. Hashes are stored: never change what a hasher returns (`StoredHashValuesTest`)
3. `ImageAnalysisService` — color vs grayscale classification

See [@~/docs/design/image-validation.md](../docs/design/image-validation.md).

## Storage

- All persistence goes through `FileSystemComicStorageFacade`. Atomic writes (write-temp-then-move). Never write directly with `Files.write` for JSON metadata.
- Read JSON state through `JsonStateFile` (`comic-common`), never with an `exists()` check and a catch that starts empty: the next save would wipe a file that merely couldn't be read. See [@~/docs/storage/overview.md](../docs/storage/overview.md#reading-state-files).
- Change a comic with `ComicRecordService.updateComic(id, change)`: a function of the comic as it is now, never a copy read before a download.
- Layout: `${comics.cache.location}/<ComicDirName>/<yyyy>/<yyyy-MM-dd>.png` with a `.json` metadata sidecar beside each strip, plus per-comic `avatar.png` and index files; `ComicIdentifier.getDirectoryName()` gives the directory name. See [@~/docs/storage/comic-data.md](../docs/storage/comic-data.md).

## Caching

- **Do not cache images, strips or navigation results in memory.** Caching has served the wrong images before, which is why no such caches exist.
- The only Caffeine cache is `comicMetadata`, which holds the comic configuration list (`@Cacheable` on `ComicRecordService.getAllComics()`). Every comic write goes through `ComicRecordService.persist()`, which clears it directly: `@CacheEvict` never fires for the service's calls to itself. It is wired in comic-api's `CaffeineCacheConfiguration` and configured with `comics.cache.caffeine.*` (`CaffeineCacheProperties`). Don't add caches to it without a clear need.
- Where a small in-memory memo is justified, keep it away from anything that serves images. It needs:
  - a property that switches it off (off when unset);
  - a recheck against disk where correctness matters;
  - a WARN log on any mismatch, and a summary log line per use.

  See `remember-cached-strips` in `ComicBackfillService`, and `StripArchive` (a source's own strip list, `remember-archive-minutes`).
