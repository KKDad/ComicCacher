# Retrieval Status API

## Queries

### retrievalRecords

Get retrieval records with optional filtering, newest strip date first. Failed numbered strips without a date come last. The store keeps one record per comic and date, or strip number (a retry replaces it, keeping the attempt count and first failure) for `batch.record-purge.days-to-keep` days (default 30).

```graphql
query {
  retrievalRecords(
    comicName: String
    status: RetrievalStatusEnum
    fromDate: Date
    toDate: Date
    limit: Int = 100
  ): [RetrievalRecord!]!
}
```

**Auth:** `@hasRole(role: "OPERATOR")`

| Parameter | Type | Default | Description |
|---|---|---|---|
| `comicName` | `String` | -- | Filter by comic name |
| `status` | `RetrievalStatusEnum` | -- | Filter by retrieval status |
| `fromDate` | `Date` | -- | Start date filter |
| `toDate` | `Date` | -- | End date filter |
| `limit` | `Int` | `100` | Maximum number of records |

**Returns:** `[RetrievalRecord!]!`

```graphql
query {
  retrievalRecords(status: SUCCESS, limit: 20) {
    id
    comicName
    comicDate
    source
    status
    retrievalDurationMs
    imageSize
  }
}
```

---

### retrievalHealth

The retrieval-status page's data: the latest daily run, today's results by source, today's errors, and each comic's final result for every day in the window. Built from in-memory state only (the comic config, each comic's `available-dates.json` index, the retrieval records and the batch history), so it reads nothing from storage.

```graphql
query {
  retrievalHealth(days: Int = 30, errorLimit: Int = 20): RetrievalHealth!
}
```

**Auth:** `@hasRole(role: "OPERATOR")`

| Parameter | Type | Default | Description |
|---|---|---|---|
| `days` | `Int` | `30` | Days in the window, ending today in `batch.timezone`; capped at the record retention |
| `errorLimit` | `Int` | `20` | Most of today's errors to return |

A day's `outcome` is judged by the files first:

| Outcome | When |
|---|---|
| `ON_DISK` | The strip is on disk, whatever the record says. `recovered` is true when the record says it failed, or has a `firstFailure` from an attempt it replaced |
| `PENDING` | Today, and no `ComicDownloadJob` run that started today has finished |
| `MISSING` | A dated comic: active, a publication day, not before its first strip on disk. A numbered (indexed) source: only when an attempt failed |
| `OFF_DAY` | Anything else: no strip was due |

Each day also has `retryPending`: true while a `retryComicRetrieval` of that strip is queued or running.

`missingStreak` counts `MISSING` days back from the newest, skipping off days and a pending today. `stale` is true when the newest strip on disk is older than `expectedLatest`, the latest publication day that should have a strip by now; it catches a SUCCESS record with nothing on disk.

`noNewStrips` is what the page lists under "No new strips". It is judged only by the files on disk. For a dated comic it is true once the first strip it lacks has been due for `comics.alerts.overdue-days` (3), counted from the newest day a source that holds strips back has released. A numbered comic has no days to expect, so it is true once its newest strip is `comics.alerts.numbered-overdue-days` (14) old; one that publishes months apart (The Oatmeal) is left out once it has a strip. A comic with no strip at all has it too. An inactive comic, or one whose run has ended (Girls with Slingshots, Schlock Mercenary), never has it, with or without strips. Nothing is sent anywhere.

`todaysErrors` are the failed records (neither SUCCESS nor COMIC_UNAVAILABLE) whose `attemptedAt` is today in `batch.timezone` (backfills of older strips included), newest first. A numbered strip that failed has no date, only its `stripNumber`, so it counts as an error here and never as a day's result.

```graphql
query {
  retrievalHealth(days: 14) {
    targetDate
    lastRun { executionId status startTime durationMs }
    sources { source success unavailable rateLimited failed }
    todaysErrors { recovered record { comicName comicDate status httpStatusCode errorMessage } }
    comics {
      comicId
      comicName
      stale
      noNewStrips
      missingStreak
      days { date outcome recovered retryPending record { status errorMessage } }
    }
  }
}
```

---

### retrievalRecord

Get a specific retrieval record by ID.

```graphql
query {
  retrievalRecord(id: String!): RetrievalRecord
}
```

**Auth:** `@hasRole(role: "OPERATOR")`

| Parameter | Type | Description |
|---|---|---|
| `id` | `String!` | Record ID; treat as opaque |

**Returns:** `RetrievalRecord` (null if not found)

```graphql
query {
  retrievalRecord(id: "Dilbert_2026-03-19") {
    id
    comicName
    comicDate
    source
    status
    errorMessage
    retrievalDurationMs
    imageSize
    httpStatusCode
  }
}
```

---

### retrievalSummary

Get summary statistics of retrieval operations.

```graphql
query {
  retrievalSummary(fromDate: Date, toDate: Date): RetrievalSummary!
}
```

**Auth:** `@hasRole(role: "OPERATOR")`

| Parameter | Type | Description |
|---|---|---|
| `fromDate` | `Date` | Start date for the summary |
| `toDate` | `Date` | End date for the summary |

**Returns:** `RetrievalSummary!`

```graphql
query {
  retrievalSummary(fromDate: "2026-03-12", toDate: "2026-03-19") {
    totalAttempts
    successCount
    failureCount
    skippedCount
    successRate
    averageDurationMs
    byComic {
      comicName
      totalAttempts
      successCount
      failureCount
    }
    byStatus {
      status
      count
    }
  }
}
```

---

### retrievalRecordsForComic

Get retrieval records for a specific comic.

```graphql
query {
  retrievalRecordsForComic(comicName: String!, limit: Int = 20): [RetrievalRecord!]!
}
```

**Auth:** `@hasRole(role: "OPERATOR")`

| Parameter | Type | Default | Description |
|---|---|---|---|
| `comicName` | `String!` | -- | Comic name |
| `limit` | `Int` | `20` | Maximum number of records |

**Returns:** `[RetrievalRecord!]!`

```graphql
query {
  retrievalRecordsForComic(comicName: "Dilbert", limit: 10) {
    id
    comicDate
    status
    retrievalDurationMs
    errorMessage
  }
}
```

---

## Mutations

### deleteRetrievalRecord

Delete a specific retrieval record.

```graphql
mutation {
  deleteRetrievalRecord(id: String!): DeleteRetrievalRecordPayload!
}
```

**Auth:** `@hasRole(role: "ADMIN")`

| Parameter | Type | Description |
|---|---|---|
| `id` | `String!` | Record ID; treat as opaque |

**Returns:** `DeleteRetrievalRecordPayload!` -- `{ success: Boolean!, errors: [UserError!]! }`

```graphql
mutation {
  deleteRetrievalRecord(id: "Dilbert_2026-03-19") {
    success
    errors {
      message
      code
    }
  }
}
```

---

### purgeRetrievalRecords

Purge retrieval records older than a specified number of days.

```graphql
mutation {
  purgeRetrievalRecords(daysToKeep: Int = 7): PurgeRetrievalRecordsPayload!
}
```

**Auth:** `@hasRole(role: "ADMIN")`

| Parameter | Type | Default | Description |
|---|---|---|---|
| `daysToKeep` | `Int` | `7` | Keep records newer than this many days |

**Returns:** `PurgeRetrievalRecordsPayload!` -- `{ purgedCount: Int!, errors: [UserError!]! }`

```graphql
mutation {
  purgeRetrievalRecords(daysToKeep: 14) {
    purgedCount
    errors {
      message
    }
  }
}
```

---

### retryComicRetrieval

Queue another download of one comic's strip for one date, without waiting for the next run or a backfill. The download runs in the background on a single shared thread and records its result like any other; a 429 from the source fails it at once. While it is queued or running, the day's `retryPending` in `retrievalHealth` is true.

```graphql
mutation {
  retryComicRetrieval(comicId: Int!, date: Date!): QueueComicTaskPayload!
}
```

**Auth:** `@hasRole(role: "ADMIN")`

| Parameter | Type | Description |
|---|---|---|
| `comicId` | `Int!` | Comic id |
| `date` | `Date!` | Strip date to download |

**Returns:** `QueueComicTaskPayload!` -- `{ queued: Boolean!, comic: Comic, errors: [UserError!]! }`

Asking again while a retry is pending answers `queued: true` without queueing a second one. It is refused when the comic is unknown (`COMIC_NOT_FOUND`), the date is in the future, the strip is already on disk, the comic has no source, or its source is numbered (those only fetch their latest strip) (`VALIDATION_ERROR`), or when the work queue is full (no code).

```graphql
mutation {
  retryComicRetrieval(comicId: 42, date: "2026-03-18") {
    queued
    errors {
      message
      code
    }
  }
}
```

---

## Types

### RetrievalRecord

| Field | Type | Description |
|---|---|---|
| `id` | `String!` | Unique ID; treat as opaque (`"{comicId}_YYYY-MM-DD"`, `"{comicId}_strip-N"` for a failed numbered strip, or `"ComicName_YYYY-MM-DD"` on older records) |
| `comicId` | `Int` | Comic id (null on older records) |
| `comicName` | `String!` | Name of the comic |
| `comicDate` | `Date` | Date the comic was retrieved for. Null for a numbered strip that was asked for by number and failed |
| `stripNumber` | `Int` | The strip's number, for a numbered comic (null when it isn't known, and on older records) |
| `source` | `String` | Source provider (e.g., "gocomics", "comicskingdom") |
| `status` | `RetrievalStatusEnum!` | Retrieval status |
| `errorMessage` | `String` | Error message if retrieval failed |
| `retrievalDurationMs` | `Float` | Duration in milliseconds |
| `imageSize` | `Float` | Image size in bytes (if successful) |
| `httpStatusCode` | `Int` | HTTP status code from the source |
| `attemptedAt` | `DateTime` | When the attempt was made (null on older records) |
| `attempts` | `Int` | Attempts made at this comic and date (null on older records) |
| `firstFailure` | `FirstRetrievalFailure` | The first failed attempt, kept across retries (null if none failed, and on older records) |

### FirstRetrievalFailure

| Field | Type | Description |
|---|---|---|
| `status` | `RetrievalStatusEnum!` | How it failed |
| `attemptedAt` | `DateTime` | When it was made (null if its record was written before attempt times were kept) |

### RetrievalSummary

| Field | Type | Description |
|---|---|---|
| `totalAttempts` | `Int!` | Total retrieval attempts |
| `successCount` | `Int!` | Successful retrievals |
| `failureCount` | `Int!` | Failed retrievals, not counting `COMIC_UNAVAILABLE` |
| `skippedCount` | `Int!` | Retrievals where the source had no strip (`COMIC_UNAVAILABLE`) |
| `successRate` | `Float!` | Success rate as a percentage (0-100) of the attempts that weren't `COMIC_UNAVAILABLE` |
| `averageDurationMs` | `Float` | Average duration in ms |
| `byComic` | `[ComicRetrievalSummary!]` | Breakdown by comic |
| `byStatus` | `[StatusCount!]` | Breakdown by status |

### ComicRetrievalSummary

| Field | Type | Description |
|---|---|---|
| `comicName` | `String!` | Comic name |
| `totalAttempts` | `Int!` | Total attempts for this comic |
| `successCount` | `Int!` | Successful retrievals |
| `failureCount` | `Int!` | Failed retrievals, not counting `COMIC_UNAVAILABLE` |

### StatusCount

| Field | Type | Description |
|---|---|---|
| `status` | `RetrievalStatusEnum!` | Retrieval status |
| `count` | `Int!` | Number of records with this status |

### RetrievalStatusEnum

| Value | Description |
|---|---|
| `AUTHENTICATION_ERROR` | Authentication failed with the source |
| `COMIC_UNAVAILABLE` | Comic not available at the source |
| `NETWORK_ERROR` | Network error during retrieval |
| `PARSING_ERROR` | Failed to parse the source response |
| `RATE_LIMITED` | The source answered HTTP 429 (Too Many Requests); the source backs off and the retries ran out |
| `STORAGE_ERROR` | Failed to store the retrieved image |
| `SUCCESS` | Successfully retrieved |
| `UNKNOWN_ERROR` | Unknown error occurred |
