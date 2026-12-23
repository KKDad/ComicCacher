# Sources API

The queries and mutations behind the Sources page. Operators can read; only admins change anything. See [Comic Sources and Their Catalogs](../design/source-catalog.md) for how it works.

## GraphQL Queries

### sources / source

```graphql
query {
  sources {                     # OPERATOR
    id displayName kind hasCatalog catalogUrl canDetectStart
    catalogCount configuredCount activeCount
    lastRefreshed lastRefreshAttempt lastRefreshError refreshing
    settings { throttleMinDelayMs throttleMaxDelayMs retryMaxAttempts backfillMaxDaysBack }
  }
  source(id: "gocomics") {      # OPERATOR; null for an unknown id
    tags
    catalog(search: "peanuts", filter: NOT_CONFIGURED, tag: "Humor", first: 200) {
      totalCount
      pageInfo { hasNextPage endCursor }
      edges { node { identifier name author description tags pageUrl thumbnailUrl thumbnailPending startDate startStripNumber removedAt comic { id active enabled } } }
    }
    orphans { id name sourceIdentifier }
    fullArchives { id archive { status stripsLeft stripsGivenUp } }
  }
}
```

| Field | Type | Description |
|-------|------|-------------|
| `kind` | `SourceKind` | `DAILY` (strips by date) or `INDEXED` (numbered) |
| `catalogCount` | `Int!` | Comics the source currently lists |
| `configuredCount` / `activeCount` | `Int!` | Configured comics from the source / of those, downloading |
| `refreshing` | `Boolean!` | A catalog refresh is running now |
| `settings` | `SourceSettings!` | Effective throttle, 429 retry and backfill settings, read-only (`application.properties`) |
| `tags` | `[String!]!` | Every tag (genre or category) in the catalog, by name |
| `catalog` | `SourceCatalogConnection!` | Entries by name. `search` matches name, author, identifier or description. `filter`: `ALL`, `CONFIGURED`, `NOT_CONFIGURED`, `REMOVED`. `tag`: only entries with that tag. `first` max 500 |
| `orphans` | `[Comic!]!` | Configured comics from the source that its catalog doesn't list |
| `fullArchives` | `[Comic!]!` | Configured comics from the source whose [full archive](../design/batch-jobs.md#archivebackfilljob) is wanted |

`SourceCatalogEntry.thumbnailUrl` is null until the thumbnail has been downloaded (by `SourceCatalogJob`, or `requestCatalogThumbnails`). `description` is null and `tags` empty until the source has been read for them (Comics Kingdom's come with its catalog; GoComics' are read by `SourceCatalogJob`). `comic` is the configured comic, or null.

The `Comic` type also has fields for the page:

| Field | Type | Description |
|-------|------|-------------|
| `avatarPending` / `startPending` | `Boolean!` | An avatar download / start detection is queued or running |
| `reportedStartDate` / `reportedStartStripNumber` | `Date` / `Int` | Where the source says the comic starts, which can differ from a value an admin set |
| `archive` | `ComicArchive` | Where the comic's full archive stands; null when its source can't serve one. `status` is `OFF`, `IN_PROGRESS` or `COMPLETE` (since `completedAt`). `stripsLeft` counts what the index of stored strips lacks (null while the comic's first or newest strip isn't known), and `stripsGivenUp` what couldn't be fetched and isn't tried again. `copiedFromDev` is true on an instance that copies archives from dev (prod). Worked out from local data, never from a request |

## GraphQL Mutations

| Mutation | Role | Description |
|----------|------|-------------|
| `refreshSourceCatalog(source)` | ADMIN | Runs `SourceCatalogJob` for the source with `force=true`. Returns `TriggerBatchJobPayload`; an error when the source has no catalog or is already refreshing |
| `addComicFromCatalog(input: { source, identifier, active = true, enabled = true })` | ADMIN | Configures a catalog comic with defaults: its catalog name and author, `sourceIdentifier` = the identifier, the source's publication days (daily when it names none), and the catalog's start. Queues its avatar and, when no start is known, start detection. Errors use `VALIDATION_ERROR` (unknown entry, already configured, name taken) |
| `fetchComicAvatar(id)` | ADMIN | Queues an avatar download. `QueueComicTaskPayload { queued, comic, errors }` |
| `detectComicStart(id)` | ADMIN | Queues reading the comic's start from its source |
| `setComicFullArchive(comicId, enabled)` | ADMIN | Switches fetching the comic's full archive on or off, whatever its source's setting. On, it starts at the next hourly `ArchiveBackfillJob`. Off, a run in progress stops asking at once, and stored strips are kept. `VALIDATION_ERROR` when the source can't serve one, or where archives are copied from dev |
| `retryGivenUpStrips(comicId)` | ADMIN | Has the next `ArchiveBackfillJob` ask again for the strips given up in the full archive. Returns `{ strips }`, how many |
| `requestCatalogThumbnails(source, identifiers)` | OPERATOR | Queues thumbnail downloads, at most 100 per call. Returns `{ queued }`, the number newly queued |

The Downloading and Visible switches use `updateComic(id, { active })` and `updateComic(id, { enabled })`. Per-comic and per-source backfill use `triggerJob("ComicBackfillJob", { comic: "<id>" })` and `triggerJob("ComicBackfillJob", { source: "<id>" })`, or `ArchiveBackfillJob` with the same parameters while a full archive is in progress.

## REST Endpoint

### GET /api/v1/sources/{source}/thumbnails/{identifier}

A cached catalog thumbnail, with `Cache-Control: max-age=604800`. No authentication. Returns 404 (`no-store`) when the thumbnail hasn't been downloaded; this endpoint never starts a download.
