# Download Pipeline

End-to-end flow of the daily download: web scraping, validation, deduplication, and storage. It shows a daily (date-based) comic; an indexed one goes through `downloadLatestStrip(comic)` instead. Sources run in parallel, and each source's comics one after another.

## Sequence Diagram

```mermaid
sequenceDiagram
    participant Job as ComicDownloadJob
    participant SD as StripDownloadService
    participant DF as ComicDownloaderFacade
    participant Strategy as AbstractDailyDownloaderStrategy
    participant Source as Comic source
    participant IV as ImageValidationService
    participant SF as FileSystemComicStorageFacade
    participant DV as DuplicateImageValidationService
    participant HC as DuplicateHashCacheService
    participant IA as ImageAnalysisService
    participant IDX as ComicIndexService
    participant SNI as StripNumberIndexService

    Job->>SD: downloadStripsForDate(date, source)
    SD->>SD: Load ComicConfig, filter by active + publication day
    loop For each eligible Comic
        SD->>DF: downloadStrip(ComicDownloadRequest)
        DF->>DF: Resolve strategy from request.source
        DF->>Strategy: downloadStrip(request)

        Strategy->>Strategy: SourceThrottleService.await(source)
        Strategy->>Strategy: downloadStrip(request) [abstract]
        Strategy->>Source: HTTP GET (Jsoup)
        Source-->>Strategy: Page (GoComics: RSC page data)
        Strategy->>Strategy: Extract image URL (per source)
        Strategy->>Source: HTTP GET image URL
        Source-->>Strategy: image bytes

        Strategy->>IV: validate(imageData)
        IV->>IV: Null/empty check
        IV->>IV: Size check (max 15 MB)
        IV->>IV: ImageIO.read() decode test
        IV->>IV: Dimension check (width > 0, height > 0)
        IV->>IV: determineFormat() via ImageIO readers
        IV-->>Strategy: ImageValidationResult

        alt Validation failed
            Strategy-->>DF: ComicDownloadResult.failure()
        else Validation passed
            Strategy-->>DF: ComicDownloadResult.success(imageData)
        end

        DF->>DF: recordSuccess() or recordFailure()
        DF-->>SD: ComicDownloadResult

        alt Download successful
            SD->>SF: saveStrip(comic, date, imageData)

            SF->>IV: validateWithMinDimensions(imageData, 100, 50)
            IV-->>SF: ImageValidationResult

            alt Validation failed
                SF-->>SD: SaveResult.validationFailed()
            else Validation passed
                SF->>DV: validateNoDuplicate(comicId, name, date, imageData)
                DV->>DV: Check if duplicate detection enabled
                DV->>DV: Calculate hash via ImageHasherFactory
                DV->>HC: findByHash(comicId, name, year, hash)
                HC->>HC: loadHashesWithBackfill() if needed
                HC-->>DV: Optional<ImageHashRecord>

                alt Duplicate found (different date)
                    DV-->>SF: DuplicateValidationResult.duplicate()
                    SF-->>SD: SaveResult.duplicateSkipped()
                else Unique or same-date overwrite
                    DV-->>SF: DuplicateValidationResult.unique()
                    SF->>SF: Create directory structure
                    SF->>SF: Write image file (yyyy/yyyy-MM-dd.png)
                    SF->>HC: addImageToCache(comicId, name, date, imageData, path)
                    SF->>IDX: addDateToIndex(comicId, name, date)
                    SF->>SNI: addStripNumberToIndex() for indexed comics
                    SF->>IA: analyzeImage(comicId, name, imageData, path, validation)
                    IA->>IA: detectColorMode() via pixel sampling
                    IA-->>SF: ImageMetadata
                    SF->>SF: imageMetadataRepository.saveMetadata()
                    SF-->>SD: SaveResult.saved()
                end
            end
        end
    end
    SD-->>Job: List<ComicDownloadResult>
```

## Strategy Dispatch

`ComicDownloaderFacade` keeps a map of registered strategies keyed by source id and routes each request to the daily (date-based) or indexed (strip-number) download path. Each strategy fetches the page with Jsoup (Kevin and Kell requests the image directly), extracts the image and validates it before returning a `ComicDownloadResult`. [Downloader Strategies](downloader-strategies.md) has the class hierarchy, the per-source extraction details, throttling, and how to add a source.

## Storage Pipeline

`FileSystemComicStorageFacade.saveStrip()` executes a multi-step pipeline:

1. **Image validation** -- `validateWithMinDimensions(imageData, 100, 50)` ensures the image is decodable and meets minimum strip dimensions. The images after the first, in a strip that has several, need only be decodable.
2. **Duplicate detection** -- `DuplicateImageValidationService.validateNoDuplicate()` computes a hash and checks against the year-scoped hash cache. Same-date re-downloads are allowed (overwrite).
3. **File write** -- Creates `{cache-root}/{ComicName}/{yyyy}/{yyyy-MM-dd}.png`, after the images of `{yyyy-MM-dd}/` when the strip has [several](../storage/comic-data.md#strips-of-several-images).
4. **Hash cache update** -- `DuplicateHashCacheService.addImageToCache()` stores the hash for future dedup.
5. **Index update (CRITICAL)** -- `ComicIndexService.addDateToIndex()` adds the date to the persistent index. If this fails, the file is deleted to maintain consistency.
6. **Strip number (non-critical)** -- for indexed comics, `StripNumberIndexService.addStripNumberToIndex()` records the number as downloaded.
7. **Metadata analysis (non-critical)** -- `ImageAnalysisService.analyzeImage()` detects color mode and saves `ImageMetadata` via `ImageMetadataRepository`.

Steps 4, 6 and 7 are non-critical: failures are logged but do not fail the save. Step 5 is critical: failure triggers a rollback of the file write.

## Error Recording

`ComicDownloaderFacade` records each failed download under a `ComicRetrievalStatus`, keeping the source's HTTP status on the record when there was one.

A failed result from a strategy is filed by its `FailureKind`:

| Failure kind | Status |
|---------------|--------|
| `RATE_LIMITED` (HTTP 429 after the retries ran out) | `RATE_LIMITED` |
| `UNAVAILABLE` (no image for the date, empty or invalid image data, HTTP 404 or 410) | `COMIC_UNAVAILABLE` |
| `BLOCKED` (HTTP 403) | `NETWORK_ERROR`, with HTTP status 403 |
| `ERROR` with an HTTP status (e.g. 503) | `NETWORK_ERROR` |
| `ERROR` without one | `UNKNOWN_ERROR` |

An exception thrown by the strategy is filed by its type:

| Exception Type | Status |
|---------------|--------|
| `AccessDeniedException` | `STORAGE_ERROR` |
| Other `IOException` | `NETWORK_ERROR` |
| All others | `UNKNOWN_ERROR` |

Every attempt, failed or not, is recorded via `RetrievalStatusService.recordRetrievalResult()` in `retrieval-status.json`, with the time it was made (`attemptedAt`).
