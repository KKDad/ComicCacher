# Architecture

## Module Dependency Graph

```mermaid
graph TD
    A[comic-common\nshared DTOs, config, services]
    B[comic-metrics\ncache & storage metrics]
    C[comic-engine\ndownload, storage, batch jobs]
    D[comic-api\nREST + GraphQL API layer]
    E[comic-hub\nNext.js 16 frontend]

    B --> A
    C --> A
    C --> B
    D --> A
    D --> B
    D --> C
    E -->|HTTP/GraphQL| D
```

## Module Responsibilities

### comic-common

Shared foundation with zero external module dependencies. All other modules depend on it.

| Area | Key Classes |
|------|-------------|
| DTOs | `Comic`, `ComicConfig`, `ComicDownloadRequest`, `ComicDownloadResult`, `ComicRetrievalRecord`, `ImageDto`, `ImageValidationResult`, `DuplicateValidationResult`, `ImageMetadata`, `ImageHashRecord`, `SaveResult`, `ComicIdentifier` |
| Enums | `ImageFormat` (PNG, JPEG, GIF, BMP, WEBP, TIFF, UNKNOWN), `HashAlgorithm` (MD5, SHA256, AVERAGE_HASH, DIFFERENCE_HASH), `ComicRetrievalStatus`, `Direction` |
| Service interfaces | `ValidationService`, `DuplicateValidationService`, `AnalysisService`, `ComicStorageFacade`, `ComicConfigurationService`, `RetrievalStatusService`, `ImageHasher` |
| Infrastructure | `InspectorService`, `CacheProperties`, `ImageUtils`, `NfsFileOperations` |

### comic-metrics

Metrics collection and archival. Depends on comic-common only.

| Area | Key Classes |
|------|-------------|
| Collectors | `AccessMetricsCollector`, `StorageMetricsCollector` |
| Services | `MetricsService`, `CombinedMetricsService` |
| Persistence | `AccessMetricsRepository` |
| Archive | `MetricsArchiveService`, `MetricsArchiver` (used by `MetricsArchiveJobConfig` in comic-engine) |

### comic-engine

Download engine, filesystem storage, image validation, and Spring Batch job infrastructure. Depends on comic-common and comic-metrics.

| Area | Key Classes |
|------|-------------|
| Download strategies | `ComicDownloaderStrategy` (interface), `DailyComicDownloaderStrategy`, `IndexedComicDownloaderStrategy`, `AbstractComicDownloaderStrategy`, `AbstractDailyDownloaderStrategy`, `AbstractIndexedDownloaderStrategy`, and one concrete strategy per source (see [Registered Strategies](downloader-strategies.md#registered-strategies)) |
| Download support | `SourceThrottleService` (per-source pacing and backoff), `BrowserFetcher` (Chrome-like requests) |
| Sources and catalogs | `ComicSource` (one bean per source), `SourceRegistry`, `SourceCatalogService`, `CatalogRefreshService`, `StartDetectionService`, `CatalogDetailsService`, `CatalogThumbnailService`, `AvatarRequestService`, `SourceCatalogRepository`, `ComicValidator` |
| Promotion | `PromotionSourceService` (dev's side), `DevPromotionService` (prod's side) |
| Comics | `ComicRecordService` (the comics and `comics.json`), `StripDownloadService`, `StripQueryService`, `ComicAvatarService` |
| Facades | `DownloaderFacade` / `ComicDownloaderFacade`, `ComicStorageFacade` / `FileSystemComicStorageFacade` |
| Retries | `StripRetryService` (the Retrieval Status page's Retry button) |
| Storage | `FileSystemComicStorageFacade`, `ComicIndexService`, `StripNumberIndexService`, `DuplicateImageHashRepository`, `ImageMetadataRepository`, `JsonRetrievalStatusRepository` |
| Validation | `ImageValidationService`, `DuplicateImageValidationService`, `DuplicateHashCacheService`, `ImageHasherFactory` |
| Hash algorithms | `MD5ImageHasher`, `SHA256ImageHasher`, `AverageImageHasher`, `DifferenceImageHasher` |
| Analysis | `ImageAnalysisService` (color/grayscale detection via pixel sampling) |
| Batch infrastructure | `CronJobScheduler`, `ManualJobLauncher`, `SchedulerTriggers`, `StartupJobRunner`, `SchedulerStateService`, `JsonBatchExecutionTracker`, `BatchExecutionHistory`, `BatchJobBaseConfig` |
| Batch jobs | `ArchiveBackfillJobConfig`, `ComicDownloadJobConfig`, `ComicBackfillJobConfig`, `AvatarBackfillJobConfig`, `ImageMetadataBackfillJobConfig`, `MetricsArchiveJobConfig`, `PromoteFromDevJobConfig`, `RetrievalRecordPurgeJobConfig`, `SourceCatalogJobConfig` |
| Batch support | `ComicBackfillService`, `ArchiveBackfillService`, `BackfillStrategy` (window, history and archive), `BackfillRun`, `BackfillCandidates`, `BackfillConfigurationService`, `BackfillStateService`, `StripTextMigrationService`, `BatchJobMonitoringService`, `LoggingJobExecutionListener` |
| Health | `SchedulerHealthCheck` |

### comic-api

REST + GraphQL API layer. Depends on all three backend modules.

| Area | Key Classes |
|------|-------------|
| GraphQL Resolvers | `AuthResolver`, `BatchJobResolver`, `ComicMutationResolver`, `ComicResolver`, `DevTokenResolver` (dev only), `HealthResolver`, `MetricsResolver`, `PreferenceResolver`, `RetrievalResolver`, `SourceResolver`, `UserResolver` (plus dataloaders and type resolvers in `api/resolver/`) |
| REST Controllers | `ComicController` (strip and avatar images), `SourceCatalogController` (catalog thumbnails), `PromotionController` (dev to prod strip copy) |
| Services | `JsonRetrievalStatusService`, `AuthService` / `JwtAuthService`, `UserService`, `PreferenceService`, `HealthService` / `SystemHealthService`, `RetrievalHealthService`, `MailService` / `GmailMailService` |
| Persistence | `UserService`, `PreferenceService` and the comics read and write through `ApplicationConfigurationFacade` |
| Security | JWT-based authentication via `JwtAuthService`, `TokenVerifier` and `JwtTokenFilter`; `PromotionTokenFilter` guards the promotion endpoints |

### comic-hub

Next.js 16 App Router frontend with httpOnly cookie auth, server-side GraphQL proxy, and codegen-generated hooks.

## Comic Services and Facades

The comic services in `engine.management` each do one job, and use the facades below them for downloading and storage. A caller injects the service it needs; there is no class in front of them.

```mermaid
graph TD
    API[comic-api resolvers and controllers]
    JOBS[Batch jobs]
    SD[StripDownloadService]
    SQ[StripQueryService]
    AV[ComicAvatarService]
    CR[ComicRecordService]
    DF[DownloaderFacade\nComicDownloaderFacade]
    SF[ComicStorageFacade\nFileSystemComicStorageFacade]
    CC[ComicConfigurationService]

    API --> CR
    API --> SQ
    API --> AV
    JOBS --> SD
    JOBS --> AV
    SD --> CR
    SQ --> CR
    AV --> CR
    SD --> DF
    SD --> SF
    SD --> CC
    SQ --> SF
    AV --> DF
    AV --> SF
    CR --> SF
    CR --> CC
    DF --> GoComics[GoComicsDownloaderStrategy\nDaily]
    DF --> CK[ComicsKingdomDownloaderStrategy\nDaily]
    DF --> FF[FreefallDownloaderStrategy\nIndexed]
    DF --> XK[XkcdDownloaderStrategy\nIndexed]
    DF --> QC[QuestionableContentDownloaderStrategy\nIndexed]
    DF --> KK[KevinAndKellDownloaderStrategy\nDaily]
    DF --> PA[PennyArcadeDownloaderStrategy\nDaily]
    DF --> CH[CyanideAndHappinessDownloaderStrategy\nDaily]
    DF --> SM[SmbcDownloaderStrategy\nDaily]
    DF --> WL[WildeLifeDownloaderStrategy\nIndexed]
    DF --> GWS[GirlsWithSlingshotsDownloaderStrategy\nIndexed]
    DF --> CAD[CtrlAltDelDownloaderStrategy\nDaily]
    DF --> SMM[SchlockMercenaryDownloaderStrategy\nIndexed]
    DF --> TOM[TheOatmealDownloaderStrategy\nIndexed]
    SF --> IV[ImageValidationService]
    SF --> DV[DuplicateImageValidationService]
    SF --> IA[ImageAnalysisService]
    SF --> CIS[ComicIndexService]
    SF --> SNI[StripNumberIndexService]
```

### Comic services

| Class | Job |
|-------|-----|
| `ComicRecordService` | The comics themselves: list, create, change, delete. The only writer of `comics.json`, so it owns the lock on it and the cached list. The other three depend on it, and it depends on none of them |
| `StripDownloadService` | Downloads and saves strips: the daily run, and single strips for the backfill and for retries. Every path ends in `saveDownloadedStrip()`, which skips a comic deleted meanwhile and records the strip with `ComicRecordService.updateComic(id, change)` |
| `StripQueryService` | Reads stored strips: by date, first and last, windows, random dates |
| `ComicAvatarService` | Reads, downloads and saves avatars |

### DownloaderFacade (ComicDownloaderFacade)

Coordinates comic downloads using a strategy registry (`Map<String, ComicDownloaderStrategy>`). `SourceRegistry` registers them at startup by source name (such as `"gocomics"`). The facade:

1. Resolves the correct strategy from the request's `source` field
2. Routes to the appropriate download method based on strategy type (daily vs. indexed)
3. Records success/failure via `RetrievalStatusService`
4. Provides indexed-comic-specific methods: `downloadLatestStrip()`, `downloadStrip()`, `isIndexedSource()`

See [Downloader Strategies](downloader-strategies.md) for the full class hierarchy and guide for adding new sources.

### ComicStorageFacade (FileSystemComicStorageFacade)

Abstracts all filesystem operations. On save, it runs a full pipeline: image validation, duplicate detection, file write, hash cache and index updates, and metadata analysis. On read, it provides navigation (next/previous/newest/oldest dates) through `ComicIndexService`.

## Caffeine Caching

ComicCacher uses an in-memory Caffeine cache to reduce NFS reads for frequently accessed metadata. The cache is enabled by default (`comics.cache.caffeine.enabled=true`) and configured in `CaffeineCacheConfiguration`.

### comicMetadata Cache

The single active cache stores `Comic` configuration data:

| Setting | Property | Default |
|---------|----------|---------|
| Max entries | `comics.cache.caffeine.metadata.max-size` | `60` |
| TTL | `comics.cache.caffeine.metadata.ttl-minutes` | `60` |

**Cached operations** (in `ComicRecordService`):
- `getAllComics()` -- cached under key `allComics`
- Dropped on every comic write: every write goes through `ComicRecordService.persist()` (and `deleteComic()`, `refreshComicList()`), which clears the cache directly. A change to an existing comic is a function passed to `updateComic(id, change)`, which applies it to the comic as it is at that moment, under the lock: never save a copy read before a download or other slow work. Annotations wouldn't work here: `persist()` is called from inside the class, which skips Spring's proxy

## Build System

Gradle multi-module project with centralized dependency management in the root `build.gradle`. All modules share:

- Java 25 toolchain
- JaCoCo coverage enforcement (per-module thresholds)
- Checkstyle via `config/checkstyle/checkstyle.xml`
- Lombok annotation processing

The `testAll` task runs all tests across all subprojects and enforces coverage thresholds.
