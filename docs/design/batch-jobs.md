# Batch Jobs

## Shared Infrastructure

All batch jobs are built on Spring Batch and share a common scheduler framework in `comic-engine`.

### CronJobScheduler

The one scheduler class: each job has a `CronJobScheduler` bean. It provides:

- Cron-based runs, by default at most one a day, with missed execution detection at startup and pause/resume
- Job execution via `JobOperator.start(Job, JobParameters)` (Spring Batch 6 API)
- Automatic `runId` parameter generation with timestamp for unique executions
- `trigger` parameter tracking (`SCHEDULED`, `MANUAL`, `STARTUP_MAKEUP`)
- One log line at startup with the schedule and next run, and one at each launch and end

Constructor signature:

```java
public CronJobScheduler(
    Job job,
    String cronExpression,
    String timezone,
    JobOperator jobOperator,
    BatchExecutionHistory executionHistory)

public CronJobScheduler(
    Job job,
    String cronExpression,
    String timezone,
    JobOperator jobOperator,
    BatchExecutionHistory executionHistory,
    String description)
```

Key methods:

- `executeScheduled()` -- Called at each cron time by the trigger `SchedulerTriggers` registers. Checks pause state and whether the job already ran today before executing.
- `triggerManually()` -- For API-driven manual runs. Bypasses the "already ran today" check. Runs in the background through `ManualJobLauncher` (a `TaskExecutorJobOperator` on `manualJobTaskExecutor`, `manual-job-*` threads with `MdcTaskDecorator`, so the job's log lines keep the request's `req=` and `user=`) and returns the execution id at once. Scheduled and `STARTUP_MAKEUP` runs stay on the calling thread. Each scheduler's lock allows one run of its job at a time and is released when the run ends, on whichever thread.
- `runMissedExecutionIfNeeded()` -- Called by `StartupJobRunner` on application startup. Compares current time against the cron schedule; if past the scheduled time and job hasn't run today, triggers a `STARTUP_MAKEUP` run, unless the scheduler's precondition (`setPrecondition`) says there is nothing to do. "Today" is the date in `batch.timezone`, not the JVM's zone.

### JsonBatchExecutionTracker

The `JobExecutionListener` every job registers. When a run starts and ends it:

- Sets the MDC context (`batchJobName`, `batchJobExecutionId`, `batchLogPath`) that gives each run its own log file
- Logs the start and end banners
- Records the run in `BatchExecutionHistory`

Each execution is captured as a `BatchExecutionSummary` containing: execution ID, job name, status, exit code, start/end times, parameters, step summaries (`BatchStepSummary` with read/write/filter/skip/commit/rollback counts), and error messages.

### BatchExecutionHistory

Owns `batch-executions.json` in the cache directory, and the execution IDs.

- Keeps each job's executions from the last `batch.tracking.history-days` days (default 30), always including its newest, and drops history for jobs that no longer exist (not in `BatchJobBaseConfig.KNOWN_JOBS` and without a job bean). A job switched off in configuration keeps its history
- Handles migration from legacy single-entry format to list format
- Reads and writes through `JsonStateFile`: atomic writes, and a file that can't be read is never overwritten. Runs that finish meanwhile are added to it later
- Provides query methods: `getLastExecution()`, `getExecutionHistory()`, `getExecutionHistoryForDateRange()`, `getExecution()`, `hasJobRunToday()`

Execution IDs come from this file: one more than the highest so far. Spring Batch's own IDs live in an in-memory H2 database and start at 1 again after a restart, so the API never shows them; `stableExecutionId()` translates. Log lines tagged `job=` and `execution N` still carry Spring Batch's ID, and `Stable execution ID` in the first lines of a run links the two.

### SchedulerStateService

Manages runtime pause/resume state for schedulers. State is persisted to `scheduler-state.json` so it survives restarts. Uses a `SchedulerState` record containing `paused`, `lastToggled`, and `toggledBy` fields. Spring injects the service into each `CronJobScheduler` through its setter.

### StartupJobRunner

Listens for `ApplicationReadyEvent` (ordered at 100) to check for missed job executions. It hands the check to a background thread (`startup-catch-up`) and returns straight away, so readiness and `/actuator/health` don't wait for makeup runs. That thread calls `runMissedExecutionIfNeeded()` on each `CronJobScheduler` bean in turn, lightest `@CatchUpWeight` first (on the scheduler's `@Bean` method; 0 without one, and equal weights keep their registration order). `PromoteFromDevJob` weighs -10 and `ComicDownloadJob` -5: after a restart that missed both, promotion copies dev's strips before the download fetches them, and today's strips aren't held up behind the maintenance jobs. `batch.startup-catch-up.enabled=false` turns makeup runs off; the integration test profiles do this. This runs after all beans are fully initialized, avoiding race conditions with strategy registration.

### SchedulerTriggers

A `SchedulingConfigurer` that registers one cron trigger per `CronJobScheduler` bean, on that scheduler's own cron expression and timezone, each calling `executeScheduled()`. A new job needs no change here.

The triggers run on Spring Boot's `TaskScheduler`. With `spring.threads.virtual.enabled=true` it starts each run on its own virtual thread, so a long job doesn't hold up the others.

**Switching a job off:** `batch.<job-key>.enabled=false` removes the job's configuration, so it has no scheduler bean and no trigger. Any one job, or all of them, can be off. A switched-off job isn't in `batchSchedulers` and can't be triggered by hand, its history stays, and the startup summary lists it as `disabled`. To stop a job without a restart, pause its scheduler (`toggleJobScheduler`).

### SchedulerHealthCheck

Reports DOWN in `/actuator/health` when a job bean has no `CronJobScheduler`, and logs one line at startup: INFO with the scheduled jobs, or ERROR naming the jobs without a scheduler. A switched-off job has neither bean, so it isn't reported.

### BatchJobBaseConfig

Holds `KNOWN_JOBS`, the name of every job, switched on or off. A switched-off job has no beans, so this set is what keeps its history (`BatchExecutionHistory`), lists it in the batch job queries, and names it in the startup summary. `SchedulerTriggersTest` fails when the set and the job configurations differ.

## Job Configurations

All jobs follow the same pattern: a `@Configuration` class that defines a `Job` bean, one or more `Step` beans, and a `CronJobScheduler` bean. All jobs register `JsonBatchExecutionTracker` as a listener. Job instance uniqueness is handled by `CronJobScheduler`, which generates a timestamp-based `runId` for each execution.

### ComicDownloadJob

**Purpose:** Downloads today's comic strips from all enabled sources.

**Config class:** `ComicDownloadJobConfig`

**Pattern:** Chunk-oriented (Reader/Processor/Writer) with chunk size 1.

- **Reader:** `ListItemReader<LocalDate>` providing `LocalDate.now(clock)`, today in `batch.timezone`
- **Processor:** Calls `StripDownloadService.downloadStripsForDate(date, source)` (the optional `source` job parameter limits it to one source), which iterates all active comics, filters by publication day, and downloads each strip
- **Writer:** Logs success/failure per comic

**Data source:** `StripDownloadService` -> `DownloaderFacade` -> each source's strategy

### Backfill Strategies

Two jobs fetch missing strips: `ComicBackfillJob` fills recent days and older gaps, and `ArchiveBackfillJob` fetches full archives. How a comic is backfilled is decided per comic by `BackfillCandidates.modeOf`, which picks one `BackfillStrategy`:

| `BackfillMode` | Strategy | Used by | What it does |
|----------------|----------|---------|--------------|
| `WINDOW` | `WindowBackfillStrategy` | GoComics | Only the days the source serves for free (`max-days-back`), newest first across all comics. No history scan, no learned horizon. A 429, or three 403s in a row, stop the source **for the rest of the day** |
| `HISTORY` | `HistoryBackfillStrategy` | Every other source | Recent days, then older gaps a few at a time, learning how far back the source goes |
| `ARCHIVE` | `ArchiveBackfillStrategy` | Comics whose full archive is wanted | Every strip back to the comic's first, then never again |

`ComicSource.backfillMode()` gives a source's usual mode. A comic uses `ARCHIVE` instead when its source can serve a full archive (`ComicSource.archiveAvailable()`, true for sources that carry one comic) and it is wanted: the comic's **Full archive** switch on the Sources page (`fullArchive` in `comics.json`), or until an admin has used that, `batch.comic-backfill.sources.<id>.full-archive`. It is on for Freefall, Kevin and Kell, Penny Arcade, Questionable Content, The Oatmeal and xkcd.

```mermaid
flowchart LR
    C[Comic] --> M{modeOf}
    M -->|WINDOW| W[Last 14 days]
    M -->|HISTORY| H[Recent days, then older gaps]
    M -->|ARCHIVE, recent days| W2[Recent days]
    M -->|ARCHIVE, older| A[Every strip back to the first]
    W & H & W2 --> CB[ComicBackfillJob]
    A --> AB[ArchiveBackfillJob]
```

What both jobs share:

- `BackfillCandidates` lists the active comics whose source has backfill enabled, and works out a source's budget: `max-per-run`, capped by what is left of the optional `max-per-day`.
- `BackfillRun` downloads each strip and tells the strategy what it came to (`BackfillOutcome`). It stops asking a source for the rest of the run after an HTTP 429, or `DownloaderConstants.BLOCKED_IN_A_ROW_TO_STOP_SOURCE` (3) HTTP 403s in a row. It stops asking for one comic after `max-consecutive-failures` (3) failures in a row. A 429 fails at once instead of being retried, and the source still backs off through `SourceThrottleService`.
- `BackfillStateService` remembers what didn't work.

**Learned state (`backfill-state.json`, `BackfillStateService`):**
- A date that comes back unavailable, or as a duplicate of another date's image, `give-up-after` times (default 2) is skipped. An HTTP 404 or 410 counts as unavailable. HTTP 429 and 403 are never counted.
- A numbered comic's strip is given up the same way, also when its date already has a strip. Any other error on it counts too, once a day at most, so a strip that always errors is passed over while a short outage gives nothing up. For dates, other errors count only while a full archive is fetched.
- `horizon-consecutive-failures` (default 3) different dates in a row, older than the recent window, coming back unavailable set a **comic horizon**: dates on or before the newest of them are no longer scanned. Only the history strategy learns horizons.
- When `horizon-min-comics` (default 3) comics on one source have horizons within `horizon-tolerance-days` (default 2) of each other, that age becomes the **source horizon**, for example a paywall after about 7 days.
- Given-up dates and strips, and horizons, expire after `retry-given-up-after-days` (default 30). What was given up while fetching a full archive never expires. A successful download older than a horizon clears it.
- A complete archive, and the day a source was last stopped, are remembered too.
- The state is kept in memory and written as the jobs go; expired entries are dropped when it is written.
- Both jobs take `resetState=true`, which forgets all of this. With `comic` it forgets only that comic's, with `source` only that source's.

### ComicBackfillJob

**Purpose:** Backfills missing comic strips, recent days first, then older gaps.

**Config class:** `ComicBackfillJobConfig`

**Schedule:** Runs at every cron time (default `0 30 7-19/2 * * ?`, every 2 h from 90 minutes after the daily download until evening). A run that would overlap one still in progress is not launched. Before each scheduled run, `ComicBackfillService.hasMissingStrips()` checks local storage only. If nothing is missing, the run is skipped: no web requests, and no execution recorded. There is no catch-up run at startup; the next cron time picks up the work. Manual triggers always run.

**Stored-strip memory:** with `batch.comic-backfill.remember-cached-strips=true` (off when unset), `StoredStripMemory` remembers the strips it finds on disk for the rest of the day, so later checks and the run's own scan only look at the gaps again. This memory only decides which dates are scanned; it never serves images. The recent window is always rechecked on disk. Logging:
  - A remembered strip that has gone missing logs `Backfill cached-strip memory was wrong: ...` at WARN, and all of that comic's remembered strips are forgotten.
  - Each scan logs `Backfill scan: N dates checked on disk, M skipped as remembered on disk, K memory mismatches (...)`, at INFO for a run and at DEBUG for the pre-run check.
  - The daily reset logs `Backfill cached-strip memory reset for ...` at INFO.
  - Set the property to `false` to check every date on disk on every scan.

**Pattern:** Chunk-oriented with configurable chunk size (`batch.comic-backfill.chunk-size`, default 10).

- **Reader:** `ListItemReader<BackfillTask>` from `ComicBackfillService.findMissingStrips()` (step-scoped, evaluated at job run time). Per source, up to its budget:
  1. **Recent pass:** the last `recent-days` (default 7) days, newest first, across every comic. For GoComics, its whole window.
  2. **History pass:** older gaps, round-robin one per comic per round, so comics early in the alphabet can't take the whole budget. Each run takes at most `max-consecutive-failures` missing dates in a row from one comic. A numbered comic instead gives as many strips as the budget allows, newest first.
- **Processor:** Downloads each task through a `BackfillRun`, with a delay between downloads (`batch.comic-backfill.delay-between-comics-ms`, 10000 ms in `application.properties`).
- **Writer:** Logs per-chunk success, duplicate and failure counts, then flushes `BackfillStateService` (also flushed when the step ends)
- **Job parameters:** `source` (filter; options come from `SourceRegistry`), `comic` (a comic id, to backfill just that comic; the Sources page uses it), `resetState=true` (see above)
- **Scan floor:** a comic's dates are scanned back to the latest of the source's `max-days-back`, the comic's start, and any learned horizon. The start is the comic's `sourceStartDate` when known, otherwise the oldest stored strip, so a known start lets backfill reach further back than what is stored (see [start dates](source-catalog.md#start-dates)).
- **Full archives:** only the recent days of a daily comic whose full archive is wanted are filled here, and nothing of a numbered one.

**Data source:** `ComicBackfillService` identifies gaps; `StripDownloadService` downloads individual strips; `BackfillStateService` remembers what didn't work

### ArchiveBackfillJob

**Purpose:** Fetches every strip of the comics whose full archive is wanted, once.

**Config class:** `ArchiveBackfillJobConfig`

**Schedule:** Hourly (`0 15 * * * ?`). It is separate from `ComicBackfillJob` because a run can last hours and must not hold up the other sources' recent strips. A run that would overlap one in progress isn't launched, and a scheduled run is skipped, with no web request, when no archive has anything left to fetch.

**Pattern:** One tasklet, `ArchiveBackfillService.run()`. Sources run side by side on virtual threads. Each is paced only by its own throttle (`SourceThrottleService`), up to `batch.archive-backfill.max-per-run` strips (1500) and the source's `max-per-day`, if it has one. The state is saved every 25 strips, so a restart loses little, and the next run continues.

- **What an archive covers:** from the comic's first strip (`firstStripNumber`, or `sourceStartDate`) to its newest number, or for a daily comic to the day before the `recent-days`. It waits until the first strip is known (see [start dates](source-catalog.md#start-dates)). `max-days-back` and horizons don't apply.
- **Order:** newest first. Only days on the comic's schedule are asked for.
- **Complete:** once every strip is stored or given up. The history up to there is never scanned again. Strips missed since then, for example because the server was off for two weeks, are still fetched.
- **Given up for good:** a strip that fails `give-up-after` times is never asked for again, unless an admin uses **Retry N skipped** on the Sources page or runs the job with `resetState=true`. A strip that `ComicBackfillJob` gave up is still tried.
- **Reopened** when the comic's start moves earlier, its source changes, given-up strips are to be retried, or the job runs with `resetState=true`. A strip file deleted by hand isn't noticed; use `resetState=true` with the comic's id.
- **A broken site:** the comic is left until the next run after `max-consecutive-failures` failed downloads in a row. For a numbered comic, strips that aren't there count too, so a redesigned site doesn't get the whole archive given up at once. A daily comic's archive has many days without a strip, so those don't count.
- **Job parameters:** `source`, `comic`, `resetState`, as for `ComicBackfillJob`

**On prod** the job never fetches anything: [PromoteFromDevJob](#promotefromdevjob) copies the archives dev has completed.

**Expected time** at the configured delays: Kevin and Kell (about 11,000 strips since 1995, one every 10-12 s) needs about 34 hours. The others finish within about a day.

### AvatarBackfillJob

**Purpose:** Downloads missing avatar images for all comics that have a source configured.

**Config class:** `AvatarBackfillJobConfig`

**Pattern:** Tasklet (single step).

- Delegates to `comicAvatarService.downloadMissingAvatars()`
- Requests are paced by the source's throttle (`SourceThrottleService`)

**Data source:** `ComicAvatarService` -> `DownloaderFacade` avatar download

### SourceCatalogJob

**Purpose:** Reads each source's list of comics for the Sources page, detects where a few configured comics start, reads comics' descriptions and tags, and downloads and tidies catalog thumbnails. See [Comic Sources and Their Catalogs](source-catalog.md).

**Config class:** `SourceCatalogJobConfig`

**Pattern:** Tasklet (single step).

- Refreshes each catalog older than `batch.source-catalog.max-age-days` (7); a scheduled or startup makeup run is skipped, without any request, when no catalog, details or thumbnails are due. Parameters: `source` (one source, or `ALL`) and `force=true` (ignore the age). The Sources page's Refresh button runs it for one source with `force=true`.
- Then detects starts for up to `batch.source-catalog.start-detect-per-run` (5) comics per source, reads due details for up to `batch.source-catalog.details-per-run` (100), purges thumbnails older than `comics.catalog.thumbnail-max-age-days` (365, plus 0–90 days per comic) and downloads up to `batch.source-catalog.thumbnails-per-run` (100) due ones
- Each of those stops a source at its first HTTP 429 (the source is backed off; the rest wait for the next run)
- A failed refresh fails the step after the other sources have run

**Data source:** `CatalogRefreshService`, `StartDetectionService`, `CatalogDetailsService` and `CatalogThumbnailService` → each `ComicSource`'s catalog (GoComics A–Z page, Comics Kingdom WordPress API)

### PromoteFromDevJob

**Purpose:** Copies the strips the dev instance already downloaded into prod, for the days prod is missing, so prod doesn't download them a second time. See [Promotion](../api/promotion.md) for the endpoints dev serves.

**Config class:** `PromoteFromDevJobConfig`

**Pattern:** Tasklet (single step), delegating to `DevPromotionService` for the last days and then to `ArchivePromotionService` for full archives. `DevInstance` is the client for dev's endpoints.

- Runs at 07:00, after dev's 06:00 download and before prod's own (07:30, set in `utils/prod/docker-compose.yml`), so on most days prod's download finds every strip already cached
- Parameters: `days` (default `batch.promote-from-dev.days`, 1 = today only; at most `comics.promotion.max-days`, 7), `source` (one source, or `ALL`) and `comic` (prod's comic id). A larger `days` fails the run at once
- Reads dev's manifest for the window, then for each comic enabled on prod that matches on source and source identifier (the two instances number comics separately), fetches each strip prod has no file for and saves it with `ComicStorageFacade.saveStrip`. That validates it, skips duplicates and writes the date index, image hashes and metadata sidecar (with dev's transcript and alt text), as a download would. A strip already on disk is never fetched or overwritten
- Raises the comic's `oldest` / `newest` in `comics.json` to cover what it saved
- Indexed sources are left out of the last days: their strip numbers aren't in the manifest, and prod's own download tracks them. Their full archives are copied
- **Full archives:** copies every strip of the archives dev has completed (see [ArchiveBackfillJob](#archivebackfilljob)), numbered comics too, newest first, at most `batch.promote-from-dev.archive-max-per-run` (5000) a run; the next run continues. Once every strip is here, the comic's start and strip numbers are filled in and its archive is recorded as complete
  - Dev chooses which comics get one: prod's `fullArchive` follows dev's list. A comic dev doesn't archive is backfilled on prod as usual
  - A strip prod can't store is given up after `give-up-after` tries, and **Retry N skipped** asks for it again. Three failed answers from dev in a row stop the run, and aren't held against the strips
- Only prod sets `comics.promotion.source-url`; elsewhere scheduled and startup makeup runs are skipped by its precondition and a manual run does nothing. The job stays registered there, so every environment runs the same jobs and only the missing URL keeps this one idle
- Dev unreachable or rejecting the token fails the run. A strip that can't be fetched or saved is logged at WARN and counted; the rest go on, and the step fails at the end so the batch history shows it. One INFO line sums up each run: `Promoted 46 strips from http://comics-api-dev:8888 for 2026-10-01 to 2026-10-01 (comics=46 already-here=0 duplicate=0 failed=0 not-here=3) in 9120ms`

**Data source:** the dev instance's `/api/v1/promotion/**` endpoints

### ImageMetadataBackfillJob

**Purpose:** Adds the metadata file (dimensions, format, color mode) to stored images that lack one, then moves xkcd's alt text out of the transcript in sidecars written before strips had alt text.

**Config class:** `ImageMetadataBackfillJobConfig`

**Pattern:** Two tasklet steps: `imageBackfillStep` (file walk, comic by comic) and `stripTextMigrationStep`.

- Walks each configured comic's directory for image files without metadata. Skips the cache's own directories (`CacheLayout`) and `@eaDir` at any depth
- Skips a directory that belongs to no configured comic, and logs its name. A sidecar is written only once, so one written without the comic would keep a wrong id after the comic is configured
- Validates each image via `ImageValidationService`
- Analyzes via `ImageAnalysisService` (color mode detection)
- Saves metadata via `ImageMetadataRepository`
- Processes up to `batchSize * 100` images per run (configurable via `batch.image-backfill.batch-size`, default 100)
- Reads the comics from `ComicConfigurationService` on every run, so comics added since startup are included
- `stripTextMigrationStep` (`StripTextMigrationService`): for comics with source `xkcd`, a sidecar with a transcript and no alt text gets the text moved to `altText`. Local files only, and safe to repeat

**Data source:** Filesystem walk of the comics' directories

### MetricsArchiveJob

**Purpose:** Archives yesterday's access and storage metrics to persistent JSON storage.

**Config class:** `MetricsArchiveJobConfig`

**Pattern:** Tasklet (single step).

- Delegates to `metricsArchiveService.archiveMetricsForDate(yesterday)`
- Throws `IllegalStateException` on failure to mark the job as FAILED

**Data source:** `MetricsArchiveService` (from comic-metrics module), which builds combined metrics on demand via `CombinedMetricsService.buildCombinedMetrics()` and prunes archives past `comics.metrics.history-retention-days`

### RetrievalRecordPurgeJob

**Purpose:** Purges old retrieval records and batch log files beyond the retention window to prevent unbounded growth.

**Config class:** `RetrievalRecordPurgeJobConfig`

**Pattern:** Tasklet (two steps).

- **Step 1 — recordPurgeStep:** Delegates to `RetrievalStatusService.purgeOldRecords(daysToKeep)`
- **Step 2 — logPurgeStep:** Delegates to `batchJobLogService.purgeOldLogFiles(daysToKeep)` to delete old per-execution log files from `batch-logs/`
- Configurable retention via `batch.record-purge.days-to-keep` (default 30)

**Data source:** `RetrievalStatusService`, `BatchJobLogService`

## Comparison Table

| Job | Pattern | Default Cron | Enabled Default | Data Source | Key Dependencies |
|-----|---------|-------------|----------------|-------------|-----------------|
| ComicDownloadJob | Chunk (R/P/W) | `0 0 6 * * ?` | `true` | Every source, by its own strategy | `StripDownloadService` |
| ArchiveBackfillJob | Tasklet | `0 15 * * * ?` (runs only while an archive is incomplete) | `true` | `ArchiveBackfillStrategy` gap detection | `ArchiveBackfillService`, `StripDownloadService` |
| ComicBackfillJob | Chunk (R/P/W) | `0 30 7-19/2 * * ?` (several runs a day) | `true` | `ComicBackfillService` gap detection | `StripDownloadService`, `ComicBackfillService` |
| AvatarBackfillJob | Tasklet | `0 15 7 * * ?` | `true` | Web scraping (avatar pages) | `ComicAvatarService` |
| ImageMetadataBackfillJob | Tasklet (2 steps) | `0 30 6 * * ?` | `true` | Filesystem walk | `ValidationService`, `AnalysisService`, `ImageMetadataRepository` |
| MetricsArchiveJob | Tasklet | `0 30 6 * * ?` | `true` | Combined metrics built on demand | `MetricsArchiveService` |
| PromoteFromDevJob | Tasklet | `0 0 7 * * ?` (skipped where `comics.promotion.source-url` isn't set) | `true` | Dev instance's promotion endpoints | `DevPromotionService`, `ComicStorageFacade` |
| RetrievalRecordPurgeJob | Tasklet (2 steps) | `0 45 6 * * ?` | `true` | JSON retrieval records, batch log files | `RetrievalStatusService`, `BatchJobLogService` |
| SourceCatalogJob | Tasklet | `0 0 5 * * ?` (runs only when a catalog, details or thumbnails are due) | `true` | Source catalogs (A–Z page, WordPress API) | `CatalogRefreshService`, `StartDetectionService`, `CatalogDetailsService`, `CatalogThumbnailService` |

All jobs run in `batch.timezone` (`America/Toronto`), whatever the JVM's zone (UTC in the containers). Cron expressions are configurable via `batch.<job-key>.cron` properties; the table shows the defaults in `application.properties`, and prod's compose file overrides some. Code that needs today's date injects the application `Clock` (see Time Handling Rules in `CLAUDE.md`).

## Execution Flow

```mermaid
sequenceDiagram
    participant Spring as Spring Scheduler
    participant ST as SchedulerTriggers
    participant CJS as CronJobScheduler
    participant SSS as SchedulerStateService
    participant BEH as BatchExecutionHistory
    participant JBET as JsonBatchExecutionTracker
    participant JO as JobOperator
    participant Job as Spring Batch Job

    ST->>Spring: register each scheduler's cron trigger (at startup)
    Spring->>CJS: executeScheduled()
    CJS->>SSS: isPaused(jobName)?
    alt Paused
        CJS-->>Spring: skip
    else Not paused
        CJS->>BEH: hasJobRunToday(jobName)?
        alt Already ran
            CJS-->>Spring: skip
        else Not yet
            CJS->>JO: start(job, parameters)
            JO->>Job: Execute steps
            Job-->>JBET: afterJob(execution)
            JBET->>BEH: recordFinished()
            BEH->>BEH: Write to batch-executions.json
        end
    end
```

## Startup Makeup Flow

```mermaid
sequenceDiagram
    participant App as Application
    participant SJR as StartupJobRunner
    participant CJS as CronJobScheduler
    participant BEH as BatchExecutionHistory

    App->>SJR: ApplicationReadyEvent
    SJR-->>App: returns at once (checks run on the startup-catch-up thread)
    loop For each CronJobScheduler, lightest @CatchUpWeight first
        SJR->>CJS: runMissedExecutionIfNeeded()
        CJS->>BEH: hasJobRunToday(jobName)?
        alt Already ran today
            CJS-->>SJR: no action
        else Hasn't run
            CJS->>CJS: Parse cron, check if past scheduled time
            alt Past scheduled time and precondition met
                CJS->>CJS: runJob("STARTUP_MAKEUP")
            end
        end
    end
```
