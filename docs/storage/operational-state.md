# Operational State Files

Seven JSON files and the daily metrics snapshots track runtime state, job history and metrics. All are located in the cache root directory (`comics.cache.location`).

## File Inventory

| File | Purpose | Module | Responsible Class | Atomic Write |
|:---|:---|:---|:---|:---|
| `batch-executions.json` | Spring Batch job execution history | `comic-engine` | `BatchExecutionHistory` | Yes |
| `retrieval-status.json` | Comic retrieval attempt records | `comic-engine` | `JsonRetrievalStatusRepository` | Yes |
| `scheduler-state.json` | Scheduler pause/resume state | `comic-engine` | `SchedulerStateService` | Yes |
| `backfill-state.json` | What the comic backfill learned: given-up dates and strips, history horizons, complete archives, daily attempt counts | `comic-engine` | `BackfillStateService` | Yes |
| `source-catalog.json` | Every source's list of comics, for the Sources page | `comic-engine` | `SourceCatalogRepository` | Yes |
| `theoatmeal-comics.json` | The Oatmeal's comics by name, in the order they are numbered | `comic-engine` | `TheOatmealDownloaderStrategy` | Yes |
| `access-metrics.json` | Per-comic access statistics | `comic-metrics` | `AccessMetricsRepository` | Yes |
| `metrics-history/{yyyy-MM-dd}.json` | Daily snapshot of combined metrics | `comic-metrics` | `MetricsArchiver` | Yes |

A corrupt file is moved aside and an unreadable one is never overwritten: see [Reading State Files](overview.md#reading-state-files).

---

## 1. batch-executions.json

Tracks Spring Batch job execution history. Written after each job completion via `JobExecutionListener`. The legacy single-entry-per-job format is still read and converted to the list format.

**Retention:** each job keeps the executions that started in the last `batch.tracking.history-days` days (default: **30**), and always its newest one, so a job that runs rarely still shows its last run. New executions are prepended. History for a job that no longer exists (e.g. the removed `MetricsUpdateJob`) is dropped on the next write; a job that is only switched off in configuration keeps its history. No job keeps more than 500 executions.

**DTO:** `Map<String, List<BatchExecutionSummary>>` (`comic-engine`)

```json
{
  "ComicDownloadJob": [
    {
      "executionId": 147,
      "jobName": "ComicDownloadJob",
      "status": "COMPLETED",
      "exitCode": "COMPLETED",
      "exitMessage": "",
      "startTime": "2025-03-18T06:30:00-04:00",
      "endTime": "2025-03-18T06:30:45-04:00",
      "errorMessage": null,
      "parameters": {
        "trigger": "SCHEDULED",
        "runId": "2025-03-18T10:30:00.012Z"
      },
      "steps": [
        {
          "stepName": "comicRetrievalStep",
          "status": "COMPLETED",
          "readCount": 1,
          "writeCount": 1,
          "filterCount": 0,
          "skipCount": 0,
          "commitCount": 1,
          "rollbackCount": 0,
          "startTime": "2025-03-18T06:30:01-04:00",
          "endTime": "2025-03-18T06:30:44-04:00"
        }
      ]
    }
  ]
}
```

### Field Reference (BatchExecutionSummary)

| Field | Type | Description |
|:---|:---|:---|
| `executionId` | `Long` | The run's ID in the API: one more than the highest in this file when it was triggered or started. Not Spring Batch's own ID, which starts at 1 again after a restart |
| `jobName` | `String` | Job name (also the map key) |
| `status` | `String` | `COMPLETED`, `FAILED`, `STARTED`, etc. |
| `exitCode` | `String` | Exit status code |
| `exitMessage` | `String` | Exit status description |
| `startTime` | `OffsetDateTime` | Job start, in `batch.timezone` |
| `endTime` | `OffsetDateTime` | Job end, in `batch.timezone` |
| `errorMessage` | `String` (nullable) | First failure exception message |
| `parameters` | `Map<String, Object>` | Job parameters |
| `steps` | `List<BatchStepSummary>` | Per-step execution details |

### Field Reference (BatchStepSummary)

| Field | Type | Description |
|:---|:---|:---|
| `stepName` | `String` | Step name |
| `status` | `String` | Step status |
| `readCount` | `int` | Items read |
| `writeCount` | `int` | Items written |
| `filterCount` | `int` | Items filtered |
| `skipCount` | `int` | Items skipped |
| `commitCount` | `int` | Chunk commits |
| `rollbackCount` | `int` | Chunk rollbacks |
| `startTime` | `OffsetDateTime` | Step start, in `batch.timezone` |
| `endTime` | `OffsetDateTime` | Step end, in `batch.timezone` |

---

## 2. retrieval-status.json

Records individual comic retrieval attempts with outcomes. Used for troubleshooting and monitoring download success rates. In-memory cached after first load.

**Purging:** `RetrievalRecordPurgeJob` at 6:45 AM with configurable retention (`batch.record-purge.days-to-keep`, default 30), by `attemptedAt`, so a backfill of an old strip keeps its record for the full window. Records written before `attemptedAt` was kept are purged by `comicDate`.

**Keys:** one record per comic and date, or per comic and strip number. A numbered strip that was asked for by number and failed has no `comicDate`: its date is only known from the strip, so filing it under a day would replace that day's result. When it succeeds later, that record, which has both, replaces the failed one. A new attempt replaces the last, carrying `attempts` and `firstFailure` over to the new record. A `STORAGE_ERROR` replacing a `SUCCESS` doesn't add to `attempts`: the failed save belongs to the download just recorded. Saving a record also replaces an older one keyed by the comic's name. See [Batch Jobs Design](../design/batch-jobs.md#retrievalrecordpurgejob).

**DTO:** `ComicRetrievalRecordStorage` wrapping `List<ComicRetrievalRecord>` (`comic-common`)

```json
{
  "lastUpdated": "2025-03-18T10:30:00-04:00",
  "records": [
    {
      "id": "1234_2025-03-18",
      "comicId": 1234,
      "comicName": "Calvin and Hobbes",
      "comicDate": "2025-03-18",
      "source": "gocomics",
      "status": "SUCCESS",
      "errorMessage": null,
      "retrievalDurationMs": 1250,
      "imageSize": 145230,
      "httpStatusCode": null,
      "attemptedAt": "2025-03-18T10:30:00Z",
      "attempts": 2,
      "firstFailure": {
        "status": "RATE_LIMITED",
        "attemptedAt": "2025-03-18T10:15:00Z"
      }
    },
    {
      "id": "5678_2025-03-18",
      "comicId": 5678,
      "comicName": "Garfield",
      "comicDate": "2025-03-18",
      "source": "gocomics",
      "status": "NETWORK_ERROR",
      "errorMessage": "Connection timed out",
      "retrievalDurationMs": 30000,
      "imageSize": null,
      "httpStatusCode": null,
      "attemptedAt": "2025-03-18T10:31:12Z",
      "attempts": 1,
      "firstFailure": {
        "status": "NETWORK_ERROR",
        "attemptedAt": "2025-03-18T10:31:12Z"
      }
    }
  ]
}
```

### Field Reference (ComicRetrievalRecord)

| Field | Type | Description |
|:---|:---|:---|
| `id` | `String` | `{comicId}_{yyyy-MM-dd}`; `{comicId}_strip-{number}` for a failed numbered strip; `{ComicName}_{yyyy-MM-dd}` on older records. Treat as opaque |
| `comicId` | `Integer` (nullable) | Comic id; null on older records |
| `comicName` | `String` | Comic name |
| `comicDate` | `LocalDate` (nullable) | Target retrieval date; null for a failed numbered strip |
| `stripNumber` | `Integer` (nullable) | Strip number of a numbered comic; null when not known, and on older records |
| `source` | `String` | Source provider (e.g., `gocomics`, `comicskingdom`) |
| `status` | `ComicRetrievalStatus` | `SUCCESS`, `NETWORK_ERROR`, `RATE_LIMITED`, `PARSING_ERROR`, `COMIC_UNAVAILABLE`, `AUTHENTICATION_ERROR`, `STORAGE_ERROR`, `UNKNOWN_ERROR` |
| `errorMessage` | `String` (nullable) | Error details if failed |
| `retrievalDurationMs` | `long` | Operation duration in milliseconds |
| `imageSize` | `Long` (nullable) | Downloaded image size in bytes |
| `httpStatusCode` | `Integer` (nullable) | HTTP status from source |
| `attemptedAt` | `OffsetDateTime` (nullable) | When the attempt was made (UTC), stamped on save; null on older records |
| `attempts` | `Integer` (nullable) | Attempts made at this comic and date, set on save; null on older records |
| `firstFailure` | `FirstFailure` (nullable) | `status` and `attemptedAt` (nullable) of the first failed attempt, set on save; null when none failed, and on older records |

---

## 3. scheduler-state.json

Persists pause/resume state for batch job schedulers so it survives application restarts. Loaded on startup, written on every state change.

Written with `NfsFileOperations.atomicWrite()`, like the other state files.

**DTO:** `Map<String, SchedulerState>` (`comic-engine`)

```json
{
  "ComicDownloadJob": {
    "paused": true,
    "lastToggled": "2025-03-18T14:30:00Z",
    "toggledBy": "admin"
  },
  "MetricsArchiveJob": {
    "paused": false,
    "lastToggled": "2025-03-17T09:00:00Z",
    "toggledBy": "admin"
  }
}
```

### Field Reference (SchedulerState record)

| Field | Type | Description |
|:---|:---|:---|
| `paused` | `boolean` | Whether the job scheduler is paused |
| `lastToggled` | `OffsetDateTime` | When the state was last changed (UTC) |
| `toggledBy` | `String` | Username who made the change |

---

## 4. backfill-state.json

What `ComicBackfillJob` and `ArchiveBackfillJob` have learned about what isn't worth asking for again. Kept in memory and written as they go; expired entries are dropped when it is written. See [Backfill Strategies](../design/batch-jobs.md#backfill-strategies) for the rules, and pass `resetState=true` to a job to forget it all, or with `source` or `comic` only theirs.

**DTO:** `BackfillState` (`comic-engine`)

```json
{
  "sources": {
    "comicskingdom": {
      "horizonDays": 7,
      "horizonDetectedAt": "2026-10-05T11:32:10Z",
      "attemptDate": "2026-10-06",
      "attemptsOnDate": 12,
      "stoppedOn": null
    }
  },
  "comics": {
    "42": {
      "name": "Calvin and Hobbes",
      "source": "gocomics",
      "horizonDate": null,
      "horizonDetectedAt": null,
      "consecutiveOldFailures": 1,
      "consecutiveOldFailuresNewest": "2026-09-14",
      "failures": {
        "2026-09-14": { "count": 2, "lastOutcome": "UNAVAILABLE", "lastAttempt": "2026-10-06T13:31:05Z", "archive": false }
      }
    },
    "57": {
      "name": "xkcd",
      "source": "xkcd",
      "stripFailures": {
        "404": { "count": 2, "lastOutcome": "UNAVAILABLE", "lastAttempt": "2026-12-24T03:15:20Z", "archive": true }
      },
      "archive": { "completedAt": "2026-12-24T03:15:22Z", "start": "1", "through": "3340" }
    }
  }
}
```

| Field | Type | Description |
|:---|:---|:---|
| `sources` | `Map<String, SourceState>` | By source id |
| `horizonDays` | `Integer` (nullable) | How many days back the source still serves strips; null when not learned |
| `attemptDate` / `attemptsOnDate` | `LocalDate` / `int` | The day being counted, and the backfill downloads attempted that day (for `max-per-day`) |
| `stoppedOn` | `LocalDate` (nullable) | The day the source refused so much that the backfill asks it for nothing more until the next. Only for sources with a window (GoComics) |
| `comics` | `Map<String, ComicState>` | By comic id |
| `horizonDate` | `LocalDate` (nullable) | Dates on or before it aren't scanned; null when not learned |
| `horizonDetectedAt` | `OffsetDateTime` (nullable) | When the source's or comic's horizon was learned (UTC) |
| `consecutiveOldFailures` / `consecutiveOldFailuresNewest` | `int` / `LocalDate` | Different old dates in a row that came back unavailable, and the newest of them |
| `failures` | `Map<String, Failure>` | By date: how often it failed (`count`), the `lastOutcome` (`UNAVAILABLE`, `DUPLICATE`, `ERROR` or `NOT_SAVED`), the `lastAttempt`, and `archive`: true when it failed while the full archive was fetched, so it never expires |
| `stripFailures` | `Map<String, Failure>` | The same by strip number, for a numbered comic |
| `archive` | `ArchiveState` (nullable) | Set once every strip of the full archive is stored or given up: when that first happened (`completedAt`), and the first (`start`) and newest (`through`) strip it covers, as dates or strip numbers |

---

## 5. access-metrics.json

Tracks per-comic access statistics (hit counts, cache performance). Loaded on startup via `@PostConstruct`. Thread-safe with `ReentrantReadWriteLock`.

**DTO:** `AccessMetricsData` (`comic-metrics`)

```json
{
  "lastUpdated": "2025-03-18T10:30:00-04:00",
  "comicMetrics": {
    "Calvin and Hobbes": {
      "comicName": "Calvin and Hobbes",
      "accessCount": 342,
      "lastAccess": "2025-03-18T10:28:00Z",
      "totalAccessTimeMs": 15400,
      "cacheHits": 310,
      "cacheMisses": 32
    }
  }
}
```

### Field Reference (ComicAccessMetrics)

| Field | Type | Default | Description |
|:---|:---|:---|:---|
| `comicName` | `String` | -- | Comic name (map key) |
| `accessCount` | `int` | `0` | Total access count |
| `lastAccess` | `String` | `""` | Last access timestamp (ISO-8601, UTC) |
| `totalAccessTimeMs` | `long` | `0` | Cumulative access time |
| `cacheHits` | `int` | `0` | Cache hit count |
| `cacheMisses` | `int` | `0` | Cache miss count |

Derived fields (computed, not persisted): `averageAccessTime` = `totalAccessTimeMs / accessCount`, `hitRatio` = `cacheHits / (cacheHits + cacheMisses)`.

---

## 6. metrics-history/{yyyy-MM-dd}.json

Daily snapshots of combined metrics. `MetricsArchiveJob` builds combined metrics on demand (`CombinedMetricsService.buildCombinedMetrics()`, from a storage scan plus `access-metrics.json`) and `MetricsArchiver` writes them under the previous day's date. Archives older than `comics.metrics.history-retention-days` (default 90) are deleted after each successful run. Combined metrics are never persisted anywhere else. `combined-metrics.json`, `last_errors.json` and `stats.json` left in the cache by older versions are unused and safe to delete; `utils/verify-json-files.sh` flags them.

**DTO:** `CombinedMetricsData` (`comic-metrics`)

```json
{
  "lastUpdated": "2025-03-18T10:30:00-04:00",
  "globalMetrics": {
    "oldestImage": "/cache/CalvinandHobbes/1985/1985-11-18.png",
    "newestImage": "/cache/Garfield/2025/2025-03-18.png",
    "years": ["1985", "1986", "2024", "2025"],
    "totalStorageBytes": 52428800000,
    "totalImageCount": 145000,
    "storageByYear": {
      "2025": 1073741824,
      "2024": 2147483648
    },
    "imageCountByYear": {
      "2025": 3500,
      "2024": 14000
    }
  },
  "perComicMetrics": {
    "Calvin and Hobbes": {
      "comicName": "Calvin and Hobbes",
      "storageBytes": 524288000,
      "imageCount": 3160,
      "averageImageSize": 165975.0,
      "yearlyStorage": {
        "2025": {
          "storageBytes": 10485760,
          "imageCount": 75
        }
      },
      "accessCount": 342,
      "lastAccess": "2025-03-18T10:28:00Z",
      "averageAccessTime": 45.0,
      "hitRatio": 0.906,
      "cacheHits": 310,
      "cacheMisses": 32
    }
  }
}
```

### Field Reference (GlobalMetrics)

| Field | Type | Default | Description |
|:---|:---|:---|:---|
| `oldestImage` | `String` | `null` | Absolute path to oldest cached image |
| `newestImage` | `String` | `null` | Absolute path to newest cached image |
| `years` | `List<String>` | `null` | All years with cached content |
| `totalStorageBytes` | `long` | `0` | Total storage across all comics |
| `totalImageCount` | `int` | `0` | Total image count across all comics |
| `storageByYear` | `Map<String, Long>` | `null` | Storage bytes per year |
| `imageCountByYear` | `Map<String, Integer>` | `null` | Image count per year |

### Field Reference (ComicCombinedMetrics)

| Field | Type | Default | Description |
|:---|:---|:---|:---|
| `comicName` | `String` | -- | Comic name (map key) |
| `storageBytes` | `long` | `0` | Total storage for this comic |
| `imageCount` | `int` | `0` | Total images for this comic |
| `averageImageSize` | `double` | `0.0` | Average image size in bytes |
| `yearlyStorage` | `Map<String, YearlyStorageMetrics>` | `{}` | Per-year breakdown |
| `accessCount` | `int` | `0` | Total access count |
| `lastAccess` | `String` | `""` | Last access timestamp (ISO-8601, UTC) |
| `averageAccessTime` | `double` | `0.0` | Average access time in ms |
| `hitRatio` | `double` | `0.0` | Cache hit ratio (0.0-1.0) |
| `cacheHits` | `int` | `0` | Cache hit count |
| `cacheMisses` | `int` | `0` | Cache miss count |

### Field Reference (YearlyStorageMetrics)

| Field | Type | Default | Description |
|:---|:---|:---|:---|
| `storageBytes` | `long` | `0` | Storage bytes for this year |
| `imageCount` | `int` | `0` | Image count for this year |

---

## 7. source-catalog.json

Every source's catalog as `SourceCatalogJob` last read it. Created by the first catalog refresh. See [Comic Sources and Their Catalogs](../design/source-catalog.md).

```json
{
  "sources": {
    "gocomics": {
      "lastRefreshed": "2026-09-28T11:00:00Z",
      "lastAttempt": "2026-09-28T11:00:00Z",
      "lastError": null,
      "entries": {
        "calvinandhobbes": {
          "name": "Calvin and Hobbes",
          "author": "Bill Watterson",
          "thumbnailUrl": "https://gocomicscmsassets.gocomics.com/.../Badge.png",
          "thumbnailSavedAt": "2026-09-28T11:20:00Z",
          "description": "Follow the adventures of Calvin and his stuffed tiger.",
          "tags": ["Newspaper Comic Strips"],
          "detailsCheckedAt": "2026-09-28T11:10:00Z",
          "detailsExpireAt": "2026-11-29T11:10:00Z",
          "startDate": "1985-11-18",
          "startCheckedAt": "2026-09-28T11:05:00Z",
          "firstSeen": "2026-09-28T11:00:00Z",
          "lastSeen": "2026-09-28T11:00:00Z",
          "removedAt": null
        }
      }
    }
  }
}
```

| Field | Type | Description |
|:---|:---|:---|
| `lastRefreshed` | `OffsetDateTime` | When the catalog was last read successfully |
| `lastAttempt` / `lastError` | `OffsetDateTime` / `String` | The last refresh attempt, and why it failed (null when it worked) |
| `entries` | `Map<String, Entry>` | By the comic's identifier at the source |
| `thumbnailUrl` | `String` | The source's image, downloaded into `tmp/catalog-thumbnails/` |
| `thumbnailSavedAt` / `thumbnailFailedAt` | `OffsetDateTime` | When the thumbnail was saved (null when none is on disk), and when its last download failed (retried a week later) |
| `description` / `tags` | `String` / `List<String>` | The source's short description and genres or categories |
| `detailsCheckedAt` / `detailsExpireAt` | `OffsetDateTime` | When they were last read from the comic's page, and when to read them again (30–90 days, random). Null `detailsExpireAt` means due, for a source whose catalog doesn't carry them |
| `startDate` / `startStripNumber` | `LocalDate` / `Integer` | Where the source says the comic starts |
| `removedAt` | `OffsetDateTime` | When the source stopped listing the comic. Entries are never deleted |

---

## 8. theoatmeal-comics.json

The names of The Oatmeal's comics, as in `https://theoatmeal.com/comics/{name}`, in the order they are numbered: the first is strip 1. Written by `TheOatmealDownloaderStrategy` when the site lists a new comic. Names are only added at the end, because `downloaded-strips.json` refers to them by number.

```json
["tapeworm", "caffeine", "tyrannosaur_crack"]
```

**Don't delete it** while the comic has strips: the list is numbered again from the site, and if a comic has been taken off since, every later number changes.

---

## Key Source Files

| File | Module |
|:---|:---|
| `BatchExecutionHistory.java` (written through `JsonBatchExecutionTracker.java`) | `comic-engine` |
| `BatchExecutionSummary.java` / `BatchStepSummary.java` | `comic-engine` |
| `JsonRetrievalStatusRepository.java` | `comic-engine` |
| `ComicRetrievalRecord.java` / `ComicRetrievalRecordStorage.java` | `comic-common` |
| `SchedulerStateService.java` | `comic-engine` |
| `BackfillStateService.java` | `comic-engine` |
| `SourceCatalogRepository.java` / `SourceCatalogState.java` | `comic-engine` |
| `AccessMetricsRepository.java` | `comic-metrics` |
| `AccessMetricsData.java` | `comic-metrics` |
| `MetricsArchiver.java` / `MetricsArchiveService.java` | `comic-metrics` |
| `CombinedMetricsData.java` / `GlobalMetrics.java` / `YearlyStorageMetrics.java` | `comic-metrics` |
