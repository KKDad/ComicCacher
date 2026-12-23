# Storage Overview

ComicCacher uses a flat-file JSON storage model on an NFS-mounted filesystem. There is no relational database. The cache root directory is configured via the `comics.cache.location` property in `CacheProperties`.

## Directory Tree Layout

```
{comics.cache.location}/                    # Cache root
  comics.json                               # Comic registry (configurable: comics.cache.config)
  users.json                                # User accounts (configurable: comics.cache.usersConfig)
  preferences.json                          # User preferences (configurable: comics.cache.preferencesConfig)
  batch-executions.json                     # Spring Batch job history
  retrieval-status.json                     # Comic retrieval attempt records
  scheduler-state.json                      # Scheduler pause/resume state
  backfill-state.json                       # Comic backfill: given-up dates, learned history horizons, daily attempt counts
  source-catalog.json                       # Every source's list of comics, for the Sources page (SourceCatalogJob)
  theoatmeal-comics.json                    # The Oatmeal's comics by name, in the order they are numbered
  access-metrics.json                       # Per-comic access counts
  metrics-history/{yyyy-MM-dd}.json         # Daily combined-metrics snapshots (MetricsArchiveJob)
  tmp/                                      # Disposable files: excluded from storage metrics, safe to delete
    catalog-thumbnails/{source}/{slug}.png  # Source catalog thumbnails, downloaded on demand
  {ComicDirName}/                           # One directory per comic
    avatar.png                              # Comic avatar image
    available-dates.json                    # Date index for fast navigation
    downloaded-strips.json                  # Downloaded strip numbers (indexed comics only)
    {Year}/                                 # One directory per year (e.g., 2025)
      {yyyy-MM-dd}.png                      # Strip image
      {yyyy-MM-dd}.json                     # Metadata sidecar
      {yyyy-MM-dd}/02.png, 03.png, ...      # The images of a strip that has several, after its first
      image-hashes.json                     # Perceptual hashes for duplicate detection
```

## Comic Directory Naming

Directory names are derived from the comic name with spaces stripped, in one place: **`ComicIdentifier.getDirectoryName()`** (`comic-common`). It falls back to `comic_{id}` when the name is null, empty, `.` or `..`, or contains a path separator. Storage, the date and strip indexes, duplicate hashes and the metadata backfill all use it.

Examples:

| Comic Name | Directory |
|:---|:---|
| `Adam At Home` | `AdamAtHome` |
| `Calvin and Hobbes` | `CalvinandHobbes` |
| `null` or `""` | `comic_42` (where 42 is the comic ID) |
| `../../etc/passwd` | `comic_42` (contains a path separator) |

## Avatar Path

Each comic stores its avatar at `{CacheRoot}/{ComicDirName}/avatar.png`. The constant is defined as `AVATAR_FILE = "avatar.png"` in `FileSystemComicStorageFacade`. Avatar images are validated before saving (format and dimensions) but have no minimum dimension requirement unlike strip images (which require at least 100x50 pixels).

## NFS Atomic Write Pattern

All JSON persistence uses `NfsFileOperations.atomicWrite()` from `comic-common` to prevent corruption during NFS network hiccups. The pattern:

1. Write content to a temporary file in the same directory: `{target}.tmp.{System.nanoTime()}`
2. Atomic move to the target path using `Files.move()` with `ATOMIC_MOVE` and `REPLACE_EXISTING` flags
3. If the move fails, delete the temp file (best-effort cleanup)

```
NfsFileOperations.atomicWrite(target, content)
  -> Files.writeString(target.tmp.{nanos}, content, UTF_8)
  -> Files.move(tmp, target, ATOMIC_MOVE, REPLACE_EXISTING)
```

Nothing writes JSON to the cache without it. Strip images and catalog thumbnails are written the same way.

## Reading State Files

A failed read must never look like an empty file, because the next save would replace everything in it. The operational state files, the date and strip indexes and the image hashes are read through `JsonStateFile` (`comic-common`):

| The file is | What happens |
|:---|:---|
| Missing | The owner starts empty |
| Corrupt: not valid JSON, empty, or `null` | It is moved to `{name}.corrupt-{yyyyMMddTHHmmssZ}` beside it (UTC), one ERROR names both files, and the owner starts empty. If it can't be moved, it counts as unreadable |
| Unreadable: any other I/O error | One ERROR for the whole outage. The file isn't written. The owner works from memory and tries the read again on its next use |

What happens to the changes kept in memory once the file can be read again:

| File | Changes made meanwhile |
|:---|:---|
| `retrieval-status.json` | Saved again on top of the file's records, in order, so attempt counts add up |
| `batch-executions.json` | Finished executions are added with the next job. Until then history shows them after the last known content |
| `scheduler-state.json` | Pauses and resumes win over the file and are saved. Jobs paused before a restart count as running until the file is read |
| `access-metrics.json` | The file's counts are added to the ones in memory |
| `downloaded-strips.json` | Added to the file's numbers, and saved with the next download |
| `image-hashes.json` | Added to the file's hashes. Meanwhile the hashes are rebuilt from the images, in memory |
| `theoatmeal-comics.json` | Nothing is kept in memory: The Oatmeal's downloads fail until the file is read |
| `backfill-state.json`, `source-catalog.json` | Dropped for the file's content: the backfill learns them again, and the next refresh reads the catalog again |
| `available-dates.json` | Doesn't wait: a complete scan of the images replaces the file. If the scan fails too, nothing is cached or written |

Nothing reads or deletes a file that was moved aside. No scan matches its name, and `utils/verify-json-files.sh` lists them.

`comics.json`, `users.json` and `preferences.json` are stricter: `ApplicationConfigurationFacade` refuses to continue on a corrupt or unreadable file.

## Non-Comic Directories

`CacheLayout` (`comic-common`) lists the cache-root directories that aren't comics: `@eaDir`, `batch-logs`, `metrics-history` and `tmp`. `StorageMetricsCollector` and `ImageMetadataBackfillJob` skip them, and comic validation refuses a comic name whose directory would be one of them.

`tmp/` holds files that can be rebuilt, such as the Sources page's catalog thumbnails. Deleting a comic moves its directory here in one step (`deleted-comic-{id}-{uuid}`) before removing the files, so it is never left with only some of its strips; what the NAS won't let go of (`@eaDir`) stays behind. Delete `tmp/` at any time.

## Renaming a Comic

A comic's directory is its name without spaces, so `updateComic` moves the directory when the name changes (`ComicRecordService.editComic`). Each comic has a lock: whatever writes into its directory (a downloaded or promoted strip, an avatar) holds it for reading through `writeToFolder`, and names the directory from the comic as it is at that moment. A rename, like a delete, takes it for writing, so it waits for writes in progress and new ones wait for it. Downloads themselves aren't blocked, only the saving. The date and strip number indexes are cached by id and directory, so a job still holding the old name can't leave an empty index behind for the new one.

The rename is refused when a directory for the new name already exists beside the old one; move or merge it by hand. If `comics.json` can't be saved, the directory is moved back. Paths stored in the sidecars and hash files keep the old directory; nothing reads them. Access metrics are kept by name, so the old name's counts stay under it.

## `@eaDir` Exclusion

The cache is typically hosted on a Synology NAS. Synology creates `@eaDir` metadata directories inside every directory for thumbnail indexing. These are excluded from all filesystem scans:

- `FileSystemComicStorageFacade` skips directories named exactly `@eaDir` (constant `EXCLUDED_SYNOLOGY_DIR`)
- `ComicIndexService` skips any directory whose name starts with `@` (constant `SYNOLOGY_METADATA_PREFIX`)

## Key Source Files

| File | Module |
|:---|:---|
| `FileSystemComicStorageFacade.java` | `comic-engine` |
| `NfsFileOperations.java` | `comic-common` |
| `JsonStateFile.java` | `comic-common` |
| `CacheProperties.java` | `comic-common` |
| `ComicIdentifier.java` | `comic-common` |
| `ComicIndexService.java` | `comic-engine` |
| `StripNumberIndexService.java` | `comic-engine` |
| `ApplicationConfigurationFacade.java` | `comic-api` |
