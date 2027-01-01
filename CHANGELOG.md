# Changelog
All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]
### Added
- `utils/cleanup.sh` deletes old comic-api and comic-ui versions from the registry and the Docker host, keeping the newest 3 releases and anything in use

## [2.7.4] - 2026-12-23
### Added
- Six comic sources, all added from the Sources page:
  - Cyanide & Happiness (explosm.net), daily from 2005-01-26 (#565)
  - Saturday Morning Breakfast Cereal (smbc-comics.com), daily from 2002-09-05 (#566)
  - Wilde Life (wildelifecomic.com), numbered, as it has changed its publication days several times (#567)
  - Girls with Slingshots' original run (girlswithslingshots.com), numbered strips 1-2008 (2004-2015). The site's later repeats aren't downloaded (#568, #595)
  - Ctrl+Alt+Del (cad-comic.com), Monday, Wednesday and Friday from 2002-10-23. Patrons get strips months early, so each is downloaded once it's free, up to 190 days later (#569, #595)
  - Schlock Mercenary (schlockmercenary.com), numbered strips 1-7348, one for each day of its run to 2020 (#570)
- Retrieval Status lists **No new strips** at the top: comics with nothing new on disk, whatever the downloads reported. A dated comic is listed once a strip has been due for `comics.alerts.overdue-days` (3), a numbered one once its newest strip is `comics.alerts.numbered-overdue-days` (14) old. Nothing is sent anywhere. The `retrievalHealth` query has the same flag as `noNewStrips` (#577)
- Comics Hub sends a Content-Security-Policy, so only its own scripts run. Every page is now rendered on request, including the sign-in pages (#576)
- New source: **The Oatmeal**, with its whole archive of about 320 comics. The site gives no dates, so each comic is dated by when its images were last uploaded (#592)
- Comics Hub: **About Comics Hub** in the account menu shows the version, build time and commit of both the UI and the API, with a button to copy them for a bug report (#581)
- A strip can be several images, shown one under the other in every reader (#588)
- The full archives of Freefall, Kevin and Kell, Penny Arcade, Questionable Content and xkcd are downloaded within a few days by a new hourly **Archive Backfill** job, and never looked at again. It used to take months (#589)
- The Sources page has a **Full archive** switch for each comic whose site carries only that comic, shows how many strips are left, and can retry the strips it skipped (#590)
- Prod copies the full archives dev has completed, instead of downloading them again (#591)

### Changed
- New passwords can be at most 72 bytes, down from 100 characters, as the rest was ignored. Existing passwords still work (#596)
- A display name can't be only spaces (#596)
- The API applies the sign-up form's rules for usernames, passwords, email addresses and display names, so a direct call can no longer create or change an account that breaks them. Existing accounts sign in as before (#575)
- GoComics is backfilled 14 days back, down from 730: that is all it serves without a subscription (#575)
- Opening Retrieval Status no longer scrolls down to the selected row of the results grid (#577)
- Internal: classes and methods are renamed to say what they are, mainly `ComicItem` to `Comic`, `downloadComic*` to `downloadStrip*` and Comics Hub's grid reader to the daily reader. No API, configuration or stored file changes (#573, #574)
- Internal: users and preferences are one service class each, and each change to them is saved as one step (#586)
- Documentation: a shorter README, with the detail moved to `docs/`, and Java standards shared between the modules (#582, #583). `TODO.md` lists the source ideas we ruled out (#563, #564)
- Dependencies: `postcss-selector-parser` updated in Comics Hub (#580)
- After GoComics refuses requests, the backfill leaves it alone for the rest of the day instead of trying again two hours later (#589)
- Resetting the backfill's memory for one comic or source no longer resets it for all of them (#589)
- "Keep me signed in" lasts 7 days without a visit, up from 24 hours (#585)

### Fixed
- Freefall, xkcd and Questionable Content keep both strips when two share a date: the second one stored goes to the nearest earlier free day. Archives used to skip it for good (#596)
- A numbered strip whose date can't be read is no longer saved as today's strip. Freefall dates it from the strips before and after, and reads titles without a comma; otherwise the download fails and says why (#596)
- Freefall #2840, whose page is titled as #2841, is downloaded (#596)
- A failed download of an old numbered strip no longer replaces today's result on Retrieval Status. Today's errors list it by its number (#596)
- Signing in with an email address works, whatever its capitals. An address that older accounts share signs in to none of them (#596)
- Questionable Content starts at strip 79 as soon as it's added, not at 1 (#596)
- A REST request with a missing parameter gets a 400 that names it, an unknown path a 404 and a wrong method a 405, instead of a 500 (#596)
- When two people register the same username or email address at once, the second is told that it's taken (#596)
- Triggering or pausing a job that doesn't exist says so, instead of calling it disabled (#596)
- A refused token or sign-in is logged once, on one line, without the token or a full email address (#596)
- Comics Hub: the page behind a full-screen strip no longer shows through its title (#596)
- Renaming a comic no longer hides its strips: its folder moves with it, and saving its strips waits until the move is done. A comic with no source identifier keeps the one its old name gave. A comic renamed before this release has two folders, which need merging by hand before it can be renamed back (#578)
- A numbered comic's backfill passes over strips that can't be saved, instead of stopping at them for good (#571)
- Adding a favourite or saving a reading position for a comic that doesn't exist, or is hidden, returns `COMIC_NOT_FOUND` (#575)
- A comic with no strips no longer fails a whole list that asks for first or last strips (#575)
- Asking for a password reset without mail configured no longer logs an error, and a bad date or id in a request logs one line instead of a stack trace (#575)
- Comics Hub: the Retrieval Status and header search boxes no longer lose letters while you type, and comic and library page titles end with "· Comics Hub" (#575)
- A comic that is deleted also leaves everyone's favorites and reading positions, so the next comic added no longer takes its place there (#587)
- A new account no longer gets the favorites and reading positions of a deleted account with the same username (#595)
- An account can't be registered with a username that differs from another only in its capitals, or with an email address that already has an account. Existing accounts are left alone (#595)
- Starting a job, or refreshing a catalog, while an earlier run is going says so, instead of "Failed to start job" (#595)
- Promotion endpoints answer a user's login token with 403, as documented, not 401. A refused REST request and a date without a strip are each logged once (#595)
- Comics Hub: on a phone, a comic's switches and menu on the Sources page stay inside its card (#595)
- Registering a username that's taken says so, instead of showing a general error (#585)
- Running Comics Hub locally no longer creates `comic-hub/AGENTS.md`, which stopped a prod deploy (#584)

## [2.7.3] - 2026-12-22
### Added
- Retrieval records count the attempts at each strip and keep the first failure across retries (`attempts` and `firstFailure` on `RetrievalRecord`). The Retrieval Status page shows them in a comic's detail panel, and a strip stays marked as recovered after a retry succeeds
- The `health` query reports the commit and branch the API was built from (#552)

### Changed
- A server render looks up the signed-in user and a comic once, however many layouts, pages and titles need them. The comic detail page is rendered on the server, and the dashboard greeting no longer asks for the user again
- The dashboard's first load arrives with its comics in the HTML: the server fetches them and the saved preferences, so the browser no longer requests them after the JavaScript loads. A section you have hidden never flashes into view
- The reader shows its first strip sooner: the server starts fetching the strips while the page loads, so the browser no longer has to ask for them before it can show one. A comic you haven't read yet still needs one request
- Documentation, GraphQL schema descriptions and Javadoc corrected against the code: all eight batch jobs and seven sources are covered, `backfill-state.json` is described, and memory in `health` is documented as MB, which is what it always was
- Login tokens are signed with a secret generated on each host, and the API no longer starts without `JWT_SECRET`. **Everyone has to sign in again once** (#545)
- Changing or resetting a password signs that account out everywhere, and `updatePassword` needs the current password in `currentPassword`. A changed role or a deleted account takes effect at once (#548)
- The sign-in form no longer applies the rules for new passwords, and sign-in calls are logged with their time and request id (#547)
- The startup summary lists all eight batch jobs (#549)
- `Comic.strips(dates)` looks up all of a query's dates in one batch instead of one at a time (#555)
- Comics Hub no longer requests GraphQL fields it doesn't use. The readers share their strip image, top bar and keyboard shortcuts (#554)
- Starting, pausing or resuming a batch job, and deleting or purging retrieval records, are written to the audit log (#558)
- Internal: the source downloaders share their failure handling, retries and hashing (#550). The source catalog, run history and strip index classes are split by job (#553), and so are `ComicManagementFacade` (#557) and `ComicResolver` (#555)

### Removed
- Integration-test properties for jobs that don't exist (`batch.reconciliation.*`, `batch.image-metadata.*`)
- `comics.metrics.enabled`. Setting it to `false` stopped the API from starting, and metrics are always on (#556)
- `batch.avatar-backfill.delay-between-downloads-ms`, which did nothing (#549)
- The `x-auth-token` CORS header, the rule for `/api/v1/auth/**`, which had no endpoints, and backend code nothing used (#550, #556)

### Fixed
- Comics Hub: an API restart or network error while your session refreshes no longer signs you out. A page left open for more than 15 minutes refreshes its session, signing out works after the session has expired, and a clear message shows when the API is down (#547)
- Signing in right after signing out works, and an expired session is reported as expired so Comics Hub refreshes it (#548)
- A JSON state file that can't be read is never overwritten. The API works from memory until the file can be read again, and keeps a corrupt one as `<name>.corrupt-<time>` (#551)
- Edits made to a comic while it downloads or its source refreshes are kept, and a start date set by hand always wins (#552)
- A comic's newest date no longer moves back, or forward for a skipped duplicate (#552)
- Deleting a comic reports a failure, and a failed delete leaves its strips alone (#552)
- A job started by hand returns the id its history and logs use, and `batchJob` finds runs from before a restart (#552)
- Comics Hub: the Metrics and Batch Jobs pages have their own browser tab titles, and job cards use the shared status colours (#560)
- Any batch job can be switched off. Its history is kept, it isn't reported as unhealthy, and the Batch Jobs page describes schedules that run several times a day (#549)
- The image metadata backfill skips folders that aren't comics and picks up new comics (#552)
- Storage metrics count images per year correctly (#552)
- Reading details and downloading thumbnails from a source stop after three refusals (HTTP 403) in a row, like other downloads (#552, #558)
- A strip keeps its transcript and alt text when its colour mode can't be worked out (#550)
- Duplicate detection no longer misses strips for good after the storage failed to return an image, and a strip with a corrupt metadata file can be shown (#558)

## [2.7.2] - 2026-12-22
### Added
- Penny Arcade (penny-arcade.com) as a comic source, published Monday, Wednesday and Friday, from 1998-11-18. It waits 1-3 s between requests and backfills 10 strips per run, up to 365 days back. The source download pool grows from 7 to 8 threads (#531)
- Retrieval Status page: admins have a **Retry** button on each missing day in a comic's detail panel, backed by the `retryComicRetrieval` mutation and `RetrievalDay.retryPending`. It isn't offered for numbered sources such as xkcd, which only fetch their latest strip (#533)
- Comics Hub logs one line per server error, with the digest and the API's request id, and the error pages show the same digest as "Error reference". The query string is never logged, as it can hold a password-reset token (#530)

### Changed
- **View Logs** on a running batch job shows the log as it's written and follows the newest lines. Before, it showed nothing until the job ended. The Retrieval Status page reloads every 15 s while the daily download runs (#532)
- A comic added from the catalog gets its source's publication days; sources that don't name any stay daily (#531)
- Comics Hub is marked `noindex, nofollow`, and no longer sends the obsolete `X-XSS-Protection` header (#530)
- `TODO.md` is cut to what's still worth doing, and the SMTP settings for password reset emails moved to `docs/api/auth.md` (#528)

### Removed
- The OpenRewrite Gradle plugin and `rewrite.yaml`; Checkstyle is what the build enforces (#529)

### Fixed
- Downloading a strip for a given date, as backfill does, never moved the comic's newest date, and saved the comic twice from a possibly stale copy, so one write could undo the other or overwrite newer details (#533)

## [2.7.1] - 2026-12-21
### Changed
- Strips up to 15 MB are accepted, up from 10 MB. Blondie's 2026-12-20 strip (11.3 MB) was rejected (#527)

## [2.7.0] - 2026-12-21
### Added
- Kevin and Kell (kevinandkell.com) as a daily comic source. A strip's image URL follows from its date, so each strip is one request. It waits 10-12 s between requests, as the site's robots.txt asks, and backfills 10 strips per run, up to 365 days back (#521)
- Questionable Content (questionablecontent.net) as a numbered comic source. The pages carry no date, so a strip is dated by its image's `Last-Modified` header in `batch.timezone`, and a missing header is an error. It starts at strip #79, as #1-78 were uploaded together and share one date (#523)
- Comics Hub: both readers have a floating reader bar with Previous, a date picker, Next and a More menu (First, Random, Latest), replacing the header icons, the phone bottom bar and the Daily Reader's date controls. The calendar greys days with no strip, and the Daily Reader has a Comics menu that jumps to a comic (#520)

### Changed
- Comics Hub readers: left is older and right is newer for arrow keys and swipes, so the phone reader now swipes sideways instead of up and down. "Newest first" only affects the desktop list order (#520)
- Faster Java build and tests: integration tests share one Spring context, and parallel builds, the configuration cache and the build cache are on (#522)
- Comics Hub dependencies: Next 16.5.2, radix-ui 1.9, lucide-react 1.93, @tanstack/react-virtual 3.15, @hookform/resolvers 7.0.21, react-day-picker 10.0.3. Dev dependencies: @graphql-codegen/cli 8, typescript-operations 7, typescript-react-query 8, @testing-library/jest-dom 8 and ESLint 10.17 (#516, #517, #525)
- Build: Gradle 9.9.4 (#515)

### Fixed
- Comics Hub: the Daily Reader showed only the first 50 comics (#520)
- Comics Hub readers: opening the newest or oldest strip on desktop selected its neighbor, a failed image stayed "didn't load" on other dates, keys changed the date behind the full-screen view, swipes did nothing with reduced motion, and the Daily Reader could go past today (#520)

### Security
- Tomcat 11.0.29, overriding the version Spring Boot 4.2.0 ships (#524)
- Updated minimatch (overridden to 11.x, as 10.x has no patched release), ws and semver in /comic-hub (#524)

## [2.6.4] - 2026-12-18
### Changed
- Spring Boot 4.2.0, which brings Logback 1.6.6 and Jackson 2.21.8 / 3.1.8 (Tomcat stays 11.0.27). Logback 1.6 replaces any MDC value used in a file path that contains `/`, so every batch job would have logged to `batch-logs/NONE.log` instead of its own file. A `BatchLogPathDiscriminator` in `logback-spring.xml` accepts only `{jobName}/{fileName}` made of letters, digits, `_`, `-` and `.` with no `..`, and keeps the per-execution batch logs where `BatchJobLogService` reads them (#513)
- Comics Hub calls the API through a small `serverGraphql()` helper instead of graphql-request, which has had no release since 7.4.0 and whose graphql peer range stops at 16. It still sends the JWT cookie and request id through `timedGraphqlFetch`, and throws on a non-2xx status or any GraphQL error. Dependabot ignores graphql 17 until `@graphql-codegen/typescript-react-query` supports it (#470)
- Comics Hub dependencies: @hookform/resolvers 7.0, Next 16.5.1, React 19.3.1, radix-ui 1.8, zustand 5.1, TanStack Query 5.108, Tailwind CSS 4.3.5, lucide-react 1.89, react-hook-form 7.93, and the `node:24.24-alpine` base image. Dev dependencies: vitest 5.1, ESLint 10.16, vite 8.4, jsdom 31, @graphql-codegen/typescript 7.0 and shadcn 4.24 (#464, #465, #475, #480, #481, #484, #487, #491, #497, #499, #509, #510, #511, #512)
- Build: Gradle 9.9.3, the integration-test plugin 2.2.6, actions/setup-java 6.3.0 and gradle/actions/setup-gradle 6.4.1 (#463, #474, #477, #483, #488, #506, #507)
- graphql-java-extended-scalars 24.1 (#504)

### Fixed
- Freefall downloads have failed since 2026-11-10, when freefall.purrsia.com started redirecting `http://` to `https://`. Its pages still loaded, but image downloads use `HttpURLConnection`, which never follows a redirect to another scheme, so every strip failed with HTTP 301. Freefall now uses `https://`. Its image URLs are resolved against the page they came from instead of being joined onto the base URL, which also produced a double slash (`…com//ff4500/…`). An image download that gets a 3xx now names the redirect target in its error, so a source that moved shows up in one log line (#492)
- The batch-job log search no longer jumps to the next match on the Enter that confirms an IME conversion (Japanese, Chinese, Korean), which moved the highlight mid-word. It checks `isComposing`, and `keyCode` 229 for Safari, which clears `isComposing` before that keydown (#501)

### Security
- Updated org.springframework.boot from 4.1.1 to 4.1.2 (#482)
- Tomcat is 11.0.27, the version Spring Boot 4.1.2 ships. `build.gradle` still forced 11.0.26, an override from when Boot shipped 11.0.24, so after the Boot update it held Tomcat a release behind. The Jackson overrides (2.21.7 / 3.1.7 for the app, and 3.3.0 on the build classpath) are gone too: Boot 4.1.2 ships 2.21.7 / 3.1.7, past every Jackson advisory, so the app runs the same versions and the build classpath goes back to 3.1.7
- Pinned Jackson 3 on the Gradle build classpath, where the Spring Boot plugin put 3.1.5, first to 3.1.7 and then, through Dependabot, to 3.3.0. This is build-time only: the application still runs Jackson 3.1.7 (#468, #472, #473, #476, #478, #489, #490)
- Updated vite from 8.3.1 to 8.3.5, hono from 4.13.9 to 4.13.13 and fast-uri from 3.1.8 to 3.1.9 in /comic-hub (#467, #469, #485)
- Updated Checkstyle from 14.3.0 to 14.4.0, which brings in guava 33.7.2 (CVE-2026-102554, memory exhaustion when deserializing compact collections; Checkstyle never deserializes untrusted data, and guava is on no other classpath). Checkstyle and JaCoCo are now declared as dependencies, as well as by `toolVersion`, so Dependabot can see and bump them

## [2.6.3] - 2026-10-12
### Added
- xkcd as a comic source. `XkcdDownloaderStrategy` reads xkcd's JSON API (`/info.0.json`, `/{n}/info.0.json`) as an indexed source, like Freefall, and `XkcdSource` lists it on the Sources page. A strip with nothing to download (404, interactive strips) is reported as `UNAVAILABLE` with a WARN line. Its alt text is kept as the strip's alt text and its JSON transcript as the transcript (#460). The per-source download pool grows from 4 to 6 threads (#457)
- The metrics page has a name search and a source filter, and each comic's name links to its reader. `ComicStorageMetric` and `ComicAccessMetric` have `comicId` and `source`, which `combinedMetrics` fills in (#452)
- Strip alt text. Every downloader returns a `StripText` (transcript and alt text) with its strips, carried through the download result, the metadata sidecar, GraphQL (`Strip.altText`) and promotion (`X-Alt-Text` header). Comics Hub uses it as the strip image's alt, and the desktop, mobile and grid readers have "Show alt text" / "Show transcript" toggles under each strip that close on the next one. GoComics and Comics Kingdom give no text yet. `ImageMetadataBackfillJob` gains a step that moves xkcd alt text already saved as a transcript into `altText` (#460)
- Full screen in the mobile reader: a top-bar button enters and leaves it (Fullscreen API), and turning a phone sideways enters it and turning it back exits. When the browser refuses without a gesture, the next tap on the strip enters instead. A sideways phone keeps the mobile reader instead of switching to the desktop one. iPhone Safari has no Fullscreen API, so the reader shows a one-time hint to add Comics Hub to the home screen; `appleWebApp` metadata names the home-screen app, and the manifest gets `id` and `scope` (#456)

### Changed
- The Retrieval Status page is built around a 30-day results grid. It shows the last daily run, per-source health, and today's errors. In the grid, the files on disk decide each cell, so a failure that a later backfill fixed no longer shows as an error. A detail panel shows the selected comic's schedule and attempts. Filters, window and selection are kept in the URL (#455)

### Fixed
- The GoComics links on the Sources page went to each comic's page on gocomics.com, which GoComics' firewall has answered with HTTP 403 from our network since 2026-10-05. They now carry the `_rsc` parameter the site's router sends (`/<slug>?_rsc=…`), which the firewall lets through, and the page loads as usual (#454)
- The metrics page showed no images or accesses for Mother Goose & Grimm and Sherman's Lagoon. `combinedMetrics` listed every comic whose name has a space twice, once under its directory name with the storage and once under its display name with the accesses, and the page kept whichever came last. The API now joins them by directory name, and the page merges rows by comic id (#452)
- A strip copied from dev by `PromoteFromDevJob` left the failed download's record in `retrieval-status.json`, so the Retrieval Status page showed it as failed although it was on disk. Each promoted strip now gets a successful retrieval record, replacing the failed one (#450)

## [2.6.2] - 2026-10-08
### Added
- Storage metrics are scanned in the background at startup (`StorageMetricsWarmup`, `comics.metrics.warm-on-startup`). Until the scan finishes, the metrics page shows the latest daily snapshot from `metrics-history/` instead of waiting: on prod the first metrics request after a restart took 53 s (#433)
- Retrieval records carry `attemptedAt` (UTC, stamped on save) and `comicId`, in `retrieval-status.json` and the `RetrievalRecord` GraphQL type. The Retrieval Status page has an "Attempted" column (#433)
- A catalog refresh fills in a configured comic's author from its catalog entry when it has none, or only the source's name ("Comics Kingdom") (#433)

### Changed
- The storage metrics scan walks the cache once and reads each image's size once, filtering by file name first, so the metadata sidecars and indexes beside the strips are never stat'ed. Before, it walked the tree four times (#433)
- GraphQL strips (`Comic.strip`, `strip`, navigation) read their size and transcript from the metadata sidecar instead of reading, decoding and base64-encoding the whole PNG, falling back to the image's header when there is no sidecar. The REST image endpoints read the PNG header for the size instead of decoding the image (#433)
- Retrieval records are purged by when the attempt was made, so a backfill of an old strip keeps its record for the full retention window. Before, the purge went by the strip's date and deleted backfill records the next morning. Ids are `{comicId}_{date}`; a new attempt replaces an older record keyed by the comic's name (#433)
- `batch-executions.json` keeps each job's runs from the last `batch.tracking.history-days` days (default 30), and always its newest run, instead of 30 runs per job (four days for `ComicBackfillJob`). History for jobs that no longer exist, such as `MetricsUpdateJob`, is dropped. Replaces `batch.tracking.max-history-per-job` (#433)
- Startup no longer rewrites `comics.json` when only the oldest and newest strip dates changed: those are updated in memory from the index. It still saves when the avatar flag or a start date is corrected, and checks avatars by file existence instead of reading each one (#433)
- Comics Hub dev dependencies: ESLint 10.12, with `settings.react.version` set to 19.3 in `eslint.config.mjs` because `eslint-plugin-react` can't detect the React version under ESLint 10 yet, and @graphql-codegen/typescript 6.1 (#436, #445)

### Fixed
- GoComics strips stopped downloading on 2026-10-05: GoComics' firewall answers every full page load of a strip page from our IP with HTTP 403. The GoComics downloader now reads the strip from the page's React Server Components payload (`?_rsc=` with `RSC: 1`), the request the site's own router makes when a reader clicks through to a date, which the firewall still serves. It takes the strip object whose date matches the requested day. Catalog start detection reads `firstDate` from the same payload for the comic's page (#443)
- A source answering HTTP 403 is no longer asked for every remaining comic. A 403 is reported as `BLOCKED` (still `NETWORK_ERROR` with status 403 in retrieval status) and never retried, and after 3 in a row from one source the daily download run skips that source's other comics, and the backfill and catalog start detection stop it until their next run. Before, prod sent GoComics about 500 refused requests a day while blocked (#443)
- The Home key in the grid reader went to 1900-01-01, expecting the API to clamp the date to the oldest strip, and showed an empty page that stayed in the URL. It now goes to the earliest strip date of the comics shown (#438)
- Daily metrics snapshots (`MetricsArchiveJob`) stored the storage scan from the first metrics request after startup, so every snapshot since a restart had the same storage numbers. The job now rescans first (#433)
- Per-comic, per-year image counts in the metrics were always 0 (#433)

### Removed
- `last_errors.json` and `ErrorTrackingService`: the file repeated the failures in `retrieval-status.json`, and nothing in the app read it. `utils/verify-json-files.sh` now lists it as obsolete, with `combined-metrics.json`. The property `comics.metrics.error-tracking.max-errors-per-comic` is gone (#433)
- `executionTime` in `batch-executions.json`, which duplicated `endTime` (#433)

### Security
- Overrode Jackson to 2.21.7 and 3.1.7 for the jackson-core and jackson-databind DoS and validator CVEs fixed in those releases; Spring Boot 4.1.1 still ships 2.21.5 and 3.1.5 (#446)
- Updated Checkstyle from 13.3.0 to 14.3.0, which drops the vulnerable plexus-utils from the Checkstyle classpath. Checkstyle 13.9 removed `JavadocStyle`; its replacement `SummaryJavadoc` now reports Javadoc first sentences without an ending period (#446)
- Updated the GraphQL codegen packages in Comics Hub so every copy of `@graphql-tools/utils` is 12.0.3 (`mergeDeep` prototype pollution, fixed in 12.0.1) (#446)
- Updated the comic-api base image from `eclipse-temurin:25.0.4_7-jre-alpine-3.24` to `eclipse-temurin:25-jre-alpine-3.24` (#434)
- Updated source-map-js from 1.2.1 to 1.2.2 in /comic-hub (CVE-2026-93749, denial of service from malicious indexed source maps) (#441)
- Updated next from 16.3.6 to 16.3.8 and nine other npm dependencies in /comic-hub (#435)
- Updated sharp from 0.35.4 to 0.35.5, shell-quote from 1.10.0 to 1.12.0 and @modelcontextprotocol/sdk from 1.30.1 to 1.32.1 in /comic-hub (#439, #440, #442)

## [2.6.1] - 2026-10-02
### Added
- Prod copies strips from dev instead of downloading them again. Dev serves `/api/v1/promotion/**` to requests carrying the shared `X-Promotion-Token`: a manifest of the strips on disk (at most 7 days) and each strip with its transcript. Prod's `PromoteFromDevJob` runs at 07:00, between dev's download and its own, and saves each strip it's missing through the same validation, duplicate check and indexing as a download, never overwriting one. A manual run takes `days` (up to 7), `source` and `comic`. Freefall is left out. Only prod sets `comics.promotion.source-url`; `run.sh` writes the shared token to `/root/comics-promotion.env` on the first deploy of either environment, which the compose files load as an optional `env_file` (Compose 2.24+) (#427)
- `@CatchUpWeight` on a scheduler's `@Bean` method orders the startup makeup runs, lightest first: `PromoteFromDevJob`, then `ComicDownloadJob`, then the rest, so after a restart prod copies strips from dev before downloading them (#428)

### Changed
- Slow GraphQL fields are logged once per request (`Slow GraphQL fields (<op>): <n> over <ms>ms, slowest …`) instead of one WARN per field; each field's time is at DEBUG. One page load on dev had logged 46 lines (#425)
- Request lines name the GraphQL operation instead of `anonymous`: comic-hub sends `operationName`, and the API falls back to the name of the document's only operation (#424)
- Startup makeup runs check the scheduler's precondition like scheduled runs, so dev no longer records an empty `PromoteFromDevJob` run after each restart (#428)

### Fixed
- A manual "Run now" held its GraphQL request and a Tomcat thread for the whole job. Manual runs now start in the background on `manual-job-*` threads (`ManualJobLauncher`) with the request's log context, and the mutation returns at once; a job still runs one at a time. Scheduled and startup makeup runs are unchanged (#426)
- Integration tests took "today" from the JVM's zone instead of `batch.timezone`, so `MetricsArchiveJobIT` and `RetrievalRecordPurgeJobIT` failed for CI runs between about 20:00 and midnight Toronto time (#430)

### Security
- Updated gradle/actions/setup-gradle from 6.3.0 to 6.4.0 (#420)

## [2.6.0] - 2026-10-01
### Added
- **Sources** page in Comics Hub (operators can look, admins change): each source's configured and downloading counts, its throttle, retry and backfill settings, and its catalog of every comic it offers. Each catalog row has **Downloading** (`active`) and **Visible** (`enabled`) switches, either of which adds a comic that isn't configured yet, plus backfill, fetch avatar and start date actions. Configured comics the source no longer lists show under "Not in the catalog" (#421)
- One `ComicSource` bean per source, collected by `SourceRegistry`, replaces `ComicDownloaderConfig` and the hard-coded source lists; adding a source means writing its downloader and one class (#421)
- `SourceCatalogJob` reads each source's catalog (GoComics A–Z page, Comics Kingdom WordPress API) into `source-catalog.json` when it is over 7 days old; the page's Refresh button runs it for one source (#421)
- Catalog rows show each comic's genres as chips that filter the list, and its description behind an info icon; search matches descriptions. Comics Kingdom's come with its catalog; GoComics' are read from each comic's about page by `SourceCatalogJob`, 100 per run, and kept a random 30–90 days (#421)
- Catalog thumbnails, downloaded by `SourceCatalogJob` (100 per source per run) and on demand for rows on screen into `{cache}/tmp/catalog-thumbnails`, which storage metrics skip. They're kept about a year, shrunk to 400 px wide, and only fetched over https from the source's image hosts (#421)
- Start dates: `sourceStartDate` / `firstStripNumber` with `startSource` (`DETECTED` or `MANUAL`), detected from Comics Kingdom's catalog and GoComics' `firstDate`, or set by an admin. A stored strip older than the start corrects it, with WARN and AUDIT lines (#421)
- `ComicBackfillJob` takes a `comic` id parameter, to backfill one comic (#421)
- Request timing in the logs: the API's request line ends with where the time went (`gql=… slowest=… storage=…`), with `Slow request:`, `Slow GraphQL field` and `Slow storage read` WARN lines at `comics.timing.slow-*-ms`. comic-hub logs `graphql <op> -> <status> in <n>ms req=<id>` for every server-side API call and sends the same `X-Request-Id`, so both logs match (#415)
- Comics Hub refreshes an expired session on page load: `proxy.ts` uses the refresh cookie to get a new access token before the page renders, so a full page load more than 15 minutes after the last one no longer sends you to `/login`. A failed refresh clears the auth cookies (#397)
- `RATE_LIMITED` retrieval status for HTTP 429s, which were recorded as `NETWORK_ERROR`; the retrieval-status page shows it with a warning badge (#401)
- `batch.startup-catch-up.enabled` (default true) turns off the startup catch-up runs; the integration test profiles turn it off (#400)
- Sandboxed tests for the deploy scripts (`utils/test/run-tests.sh`): each script runs against stub docker, ssh, registry and git, and its commands, output and audit log must match a recorded baseline. A new Utils CI job runs them with ShellCheck (#403)
- Image provenance: `build.sh` labels every image with its commit, branch and whether the tree was dirty. `deploy.sh prod` only deploys a clean build of a commit on origin/master, pinned to the digest it checked, so a dev build pushed under a release tag can't reach prod. `build.sh prod` won't reuse a version that holds a build of another master commit or an unlabelled image, and prod builds and deploys need a checkout of exactly origin/master. `--allow-unverified-image` covers images built before the labels, recorded in the audit log as `provenance=override` (#403)
- `utils/dev/docker-compose.yml`: the dev API is deployed with compose like prod, as project `comics-dev` in `/root/comics-deploy-dev`. A test checks it shares no project, container, volume or port with prod (#403)

### Changed
- Backfill scans back to a comic's known start date; before, it never went past the oldest stored strip (#421)
- `SourceCatalogJob` stops a source for the rest of the run at its first HTTP 429 when reading details, thumbnails or start dates; details and thumbnails don't retry, and the source is backed off once, honouring `Retry-After` (#421)
- `batch.timezone` is the only place the zone is set: log timestamps read it (instead of a hardcoded `America/Toronto` in `logback-spring.xml`), the job configs no longer carry their own default, and the unused `BATCH_TIMEZONE` and `CronSchedules` constants are gone. New timestamps are stored in UTC (#419)
- The build fails on main-code calls that depend on the JVM's default zone (`checkTimeZoneIndependence`, part of `check` and `testAll`), and tests run with `user.timezone=UTC` to match the containers (#419)
- Guava is no longer a dependency; GoComics uses jsoup's `selectFirst` (#416)
- Startup catch-up jobs run one after another on a background virtual thread, so the API reports healthy as soon as it starts instead of after they finish (#400)
- A 401 in the browser and the signed-in layouts send you to `/login?from=<page>`, so signing in returns you to the page you were on (#404)
- Every image in Comics Hub goes through `next/image`, including comic strips (fetched through the `/api/v1` rewrite) (#404)
- Comics Hub lint passes with no warnings (`--max-warnings=0`): typed test mocks replace 175 `as any` casts, and components follow the React Compiler rules. CI runs lint, a codegen drift check and `tsc`, and also runs on API schema changes (#404)
- Comics Hub dev dependencies: TypeScript 6.0, @graphql-codegen/typescript-operations 6 (operations only, const enums, Date/DateTime as string), @graphql-codegen/cli 7.4, jsdom 30, @vitejs/plugin-react 6. Dependabot holds TypeScript below 6.1 until typescript-eslint supports it, and `@types/node` majors until the next Node LTS (#404, #406, #407, #409)
- The utils scripts take the environment as a required first argument: `deploy.sh <dev|prod>` replaces `prod-build-and-run.sh` and `dev-build-and-run.sh`, `build.sh <dev|prod>` replaces `prod-build.sh` and both `build-docker.sh`, `remote/run.sh <dev|prod>` replaces `prod-run.sh` and `dev-run.sh`, `logs.sh <dev|prod>` replaces `fetch-prod-logs.sh`, and `tunnel.sh prod` replaces `tunnel-to-prod-api.sh`. Shared settings live in `utils/lib/common.sh` (#403)
- `run.sh` refuses to run next to the other environment's compose file (each file names its project) (#403)
- A prod rollback uses the compose file of the last successful deploy (`docker-compose.last-good.yml`), not the one just staged (#403)
- The first `deploy.sh dev` replaces the `docker run` container with a compose one and copies `dev-token.env` into `/root/comics-deploy-dev`, keeping its secret (#403)

### Fixed
- `createComic` and `updateComic` dropped `publicationDays` and `active` and couldn't set strip numbers, and `createComic` gave every new comic id 0, so a second create failed (#421)
- The comic list stayed cached for up to 60 minutes after an update, because `@CacheEvict` never fired for the facade's calls to itself; every write now clears it (#421)
- `comics(active:)` was ignored (#421)
- Hidden comics (`enabled=false`) were still shown to readers; queries, favorites and last-read entries now skip them, and their strip images return 404 (#421)
- Startup catch-up ran jobs that were paused (#417)
- Batch job and step times were about 4 hours off on prod: Spring Batch records them in the JVM's zone, which is UTC in the containers, and they were labelled with the `batch.timezone` offset. They're now converted from the JVM's zone. Records written before this fix keep the wrong time until they roll off the capped history (#419)
- "Today" came from the JVM's zone (UTC) instead of `batch.timezone`, so from 20:00 Toronto time (19:00 in winter) it was already tomorrow: the evening backfill scanned strips that didn't exist yet, and the download target date, retention cutoffs, batch log file dates and index `lastUpdated` could be a day ahead. An application `Clock` in `batch.timezone` now supplies the date (#419)
- The batch history date filter used each record's stored offset rather than the `batch.timezone` day (#419)
- A prod deploy could roll back because the API stayed OUT_OF_SERVICE while startup catch-up jobs ran inline, past the 180 s health timeout (#400)
- The startup check for whether a job already ran today used the JVM's timezone instead of `batch.timezone` (#400)
- `devToken` with no username failed on dev because no default user was set; the dev deploy now defaults it to the USER-role test account `uireview0927` (#398)
- `ImageWithFallback` showed a broken image instead of its fallback when an image failed to load (#404)
- A comic with no strips passed a null date to its dashboard tile (#404)
- A prod deploy whose `compose up` failed exited without rolling back; it now rolls back like a failed health check (#403)
- The prod deploy plan and audit log showed the digest as the version for digest-pinned images (#403)
- `deploy.sh prod` staging no longer swallows input meant for the confirm prompt, and the prompt says why it stops when it gets no answer (#403)
- `tunnel.sh` stops only its own ssh, instead of every process matching a `pkill -f` pattern (#403)
- `utils/readme-screenshots.sh` rendered every strip as "This strip didn't load": the demo API served SVG, which the Next image optimizer won't serve. It now serves PNG, and the script installs Comics Hub's dependencies first; the README screenshots are regenerated (#412)

### Security
- `sourceIdentifier` went into URLs unchecked; comic input is now validated (slug format, known source, no duplicates, reserved folder names) (#421)
- Updated jsoup from 1.22.1 to 1.23.2 (Cleaner advisory) and overrode Tomcat to 11.0.26 for the authentication and authorization CVEs fixed in 11.0.25; Spring Boot 4.1.1 still ships 11.0.24 (#411)

## [2.5.0] - 2026-09-27
### Added
- Comics Hub visual refresh: warm Newsprint (light) and charcoal Ink (dark) themes that clear WCAG AA, DynaPuff / Bricolage Grotesque / Figtree type, a Home / Today / Library / Preferences navigation with four direct tabs on phones, a new logo, app icons, web manifest and illustrations for empty and error states (#372)
- Desktop reader: PageDown, Space and the arrow keys scroll it; J/K step one strip, Home/End jump to the ends, R picks a random strip and F opens fullscreen. Labelled Prev/Next buttons, a favorite heart, month and year dropdowns in the date picker, and click a strip to open it fullscreen (#370)
- The reader keeps your place: `?date=` follows the strip being read, so refresh, back and shared links return to it, and Back / Escape stay inside the app (#370)
- The "Newest first" scroll order works: newest strip on top, scrolling back through older ones, with the keys and swipes following it (#376)
- Forgot and reset password pages, backed by new `/api/forgot-password` and `/api/reset-password` routes (emails still need SMTP; see TODO) (#342)
- Comics list with a name filter and favorite hearts; Continue Reading shows up to three comics, unread first; "New" only marks strips newer than where you last read (#371)
- Page titles on every page (`Library · Comics Hub`, the comic's name on its pages, the sign-in pages) (#371, #392)
- Dev-only `devToken` mutation for signing in to the dev instance in tests, turned on by `utils/dev-run.sh` (#365, #366)
- `utils/dev-ui.sh` runs Comics Hub against the dev API; `utils/readme-screenshots.sh` regenerates the README images from invented demo comics (#362, #374)

### Changed
- Comics Hub runs on Node 24 LTS, with dependency updates: Next 16.3, React 19.3, vitest 5, react-day-picker 10, lucide-react 1.48, shadcn 4.21 (#341, #361, #393)
- "Today's Comics" is now "Latest Updates": newest strip first, favorites first within a day. Dashboard sections keep their height, and favoriting no longer reorders the list under the pointer (#342, #371)
- Favorites, Continue Reading and the reading list see every comic, not just the first page of 50 (#342)
- The navigation is chosen by CSS breakpoints, so phones and tablets no longer render the desktop layout first; the readers show a skeleton until the screen size is known (#392)
- Every comic list (library, reader, grid, admin tables) sorts names the same way ("Baby Blues" before "BC") (#371, #382)
- Prod comic backfill runs every 2 hours from 09:00, like dev shifted by 90 minutes; it had been left on once a day (#375)
- CI uses `gradle/actions/setup-gradle`, skips comic-hub and docs-only changes, and uploads module reports on failure; Gradle 9.8.0 (#379, #385, #386)
- Docs, API docs, module notes and CLAUDE.md files match the code; GitHub bug report template asks for the `X-Request-Id` (#368, #384)

### Removed
- The legacy Selenium `GoComics` downloader and the `ComicsKingdom` / `DailyComic` classes, `selenium-java` and `webdrivermanager`, and the unused `ComicCacher.json` bootstrap loader. Production already downloaded every source with the Jsoup strategies (#378)
- OpenAPI/Swagger (springdoc, the `apidocs` profile, `generate-openapi-docs.sh`); only the two image endpoints are REST (#379)
- Unused backend classes, interface methods, properties (`comics.metrics.persist-interval-seconds`, `archive-directory`, `archive-cron`, `batch.tracking.json-file`, `comics.cache.chromeHeadless`, the Caffeine `lookahead` settings) and Spring starters; the boot jar is about 3 MB smaller (#379, #381)
- Dead Comics Hub code and unused packages (date-fns, js-cookie, msw, happy-dom, next-themes and others), the no-op `proxy.ts`, and the Postman collection for the retired REST API (#368, #382)
- Dead controls: the notification bell, the mobile hamburger, the "API" nav link and the unused comics-per-page and default-zoom settings (#342)
- `test_backend.py` (#375)

### Fixed
- Strip dates showed a day early west of Greenwich; tests now run in `America/Toronto` (#342)
- Open redirect through `?from=` on login (#342)
- The saved theme applies on every page load with no light flash, and toasts follow it instead of the OS theme (#369, #376)
- Accessibility: WCAG AA contrast, one `<h1>` per page, a skip link, labelled icon buttons, `aria-current` navigation, forms that describe each error, and the lightbox traps focus and returns it to its opener (#342, #392)
- Mobile: reader controls took taps while hidden; pages were cut off by browser bars (`dvh`); safe-area insets had no effect without `viewport-fit=cover`; the browser chrome now matches the theme (#342, #392)
- Escape in the date picker also navigated back; the daily reader's date picker offered future dates (#342)
- Desktop reader infinite scroll jumped and could loop (#363); a failed job's stack trace widened its card past the column (#364)
- Signing out, or signing in without "remember me", now clears the remember-me cookie (#376)
- Status badges, card shadows and reduced-motion follow the theme and OS setting (#376)
- `npm run codegen` produced a file that didn't compile (#382)
- `utils/verify-json-files.sh` always failed on a current cache and never checked metadata sidecars (#375)
- Scheduler state and metrics archives are written atomically; access times are stored with a UTC offset; comic directory names always go through the path-traversal guard (#383)
- The JaCoCo integration-test report was never produced (#379)

## [2.4.9] - 2026-09-25
### Changed
- Backend runs on Java 25 (toolchain, CI and the `eclipse-temurin:25.0.4_7-jre-alpine-3.24` base image), using Java 25 idioms (pattern switches, `_` for unused variables, `getFirst()`/`getLast()`)
- The Spring Boot BOM comes from the Spring Boot plugin, so the plugin version is the only Spring Boot pin. Libraries move from 4.0.6 (stale) to 4.1.1
- A download run that hits an error now ends FAILED; a corrupt `comics.json` now errors instead of showing an empty list (startup still succeeds); the dashboard "skipped" count only includes strips that are really unavailable
- `MetricsArchiveJob` builds combined metrics on demand instead of reading the stale `combined-metrics.json` (unused since 2026-01-09). Archives older than `comics.metrics.history-retention-days` are now deleted after each archive
- `dev-build-and-run.sh` deploys over ssh with a new `utils/dev-run.sh` on the Docker host, so it works from a Podman workstation
- Dependabot watches the `comic-api` and `comic-hub` Dockerfiles and stays on LTS Java and Node base images
- Comic backfill fills the last 7 days across every comic first, then older gaps round-robin, so recent misses are no longer starved by old gaps in comics early in the alphabet
- Comic backfill runs every 2 hours during the day (`0 30 7-19/2 * * ?`). A run with nothing to do is skipped without any web request, and there is no startup catch-up run
- Backfill limits are per run: `batch.comic-backfill.default-max-per-run` and `sources.<source>.max-per-run` replace the old per-day meaning of `max-per-day`. `max-per-day` is now an optional ceiling across all of a day's runs (0 = none). New `recent-days` setting
- Backfill waits 10 s between downloads (was 5 s)

### Added
- Backfill stops a source for the rest of the run on its first HTTP 429, with no retries (the source-wide backoff still applies). This includes indexed sources (Freefall)
- `backfill-state.json`: backfill gives up on dates that keep coming back unavailable or as duplicates, and learns how far back each comic and source serves strips. Settings: `give-up-after`, `horizon-consecutive-failures`, `horizon-min-comics`, `horizon-tolerance-days`, `retry-given-up-after-days`. The `resetState` job parameter clears it
- `DailyJobScheduler` options for several runs a day and a precondition that skips runs with nothing to do
- `batch.comic-backfill.remember-cached-strips`: backfill scans remember for the day which strips are on disk and recheck only the gaps and the recent window. It only steers which dates are scanned. A mismatch is logged at WARN and each scan logs a summary line. Off when unset; on in `application.properties`
- Schedulers no longer launch a job while a run of it is still in progress (a manual trigger then reports that the job failed to start)
- Support logging: `X-Request-Id` on every request plus one completion line per request, log context (`[req= user= op= job= comic= date=]`) on the console and in per-execution batch logs, compact stack traces, `AUDIT` lines for admin changes, masked emails and a startup summary

### Fixed
- All checkstyle warnings in integration tests
- Backfill counted duplicate images as successful downloads and moved the comic's oldest date back to them
- An HTTP 404 or 410 from a source is reported as unavailable rather than a transient error, so backfill can give up on the date instead of retrying it every run
- A 429 reported as a plain HTTP error (Jsoup `HttpStatusException`, e.g. from Comics Kingdom or Freefall pages) now backs the source off and counts as rate limited. Freefall no longer tries the fallback page after a 429
- Indexed latest-strip downloads back off on 429
- A failed read of the users, preferences or comics config was cached as empty, so the next save could wipe the file. It now throws, and config files are written atomically
- Strip and avatar files are written atomically
- A failed daily download run finished COMPLETED, backfill errors disappeared as filtered items, and `updateComic`/`updateAllComics` returned true on failure
- The HTTP status never reached retrieval records, and every failure was recorded as `COMIC_UNAVAILABLE`
- NPE on undecodable images; a failed hash save logged as success; misleading avatar job summary
- `MetricsArchiveJob` failed every run on dev and archived the same January snapshot every day on prod
- The storage scan counted `metrics-history/` as a comic

### Security
- A failed password reset email no longer reveals which addresses have accounts
- Removed the unused trust-all `DefaultTrustManager`
- Updated actions/setup-java from 6.0.0 to 6.0.1

## [2.4.8] - 2026-09-24
### Changed
- comic-api base image pinned to `eclipse-temurin:21.0.12_8-jre-alpine-3.24` instead of a floating tag; base images use fully qualified `docker.io/library/...` names so Podman can resolve them

### Fixed
- Mother Goose & Grimm and Sherman's Lagoon had no strips on disk since 2026-01-09: comics with `&` or `'` in their names had their date index written to a `comic_{id}/` directory the container couldn't write, and the failed index write deleted the saved strip. The index now uses the comic's strip directory
- A failed save replaces the downloader's `SUCCESS` retrieval record with `STORAGE_ERROR`
- Podman builds dropped the Docker `HEALTHCHECK` (OCI format), which would make every prod deploy roll back. `build-docker.sh` now sets `BUILDAH_FORMAT=docker`

## [2.4.7] - 2026-09-24
### Added
- GoComics HTTP 429 handling: `Retry-After` is honoured (seconds or HTTP date), otherwise exponential backoff with jitter, with retries set by `downloader.sources.<source>.retry.{max-attempts,initial-backoff-ms,max-backoff-ms}` (GoComics: 4 attempts, 60 s initial backoff, 10 min cap). Every 429 logs a WARN
- Deploy split into `utils/prod-build.sh` (workstation) and `utils/prod-run.sh` (Docker host); `prod-run.sh` accepts digest-pinned refs and rolls back to the running image's digest

### Changed
- Prod batch jobs run 90 minutes after dev's (07:30–08:45 Toronto), so dev and prod no longer hit GoComics at the same time
- Browser user agent updated to Chrome 154

### Security
- Updated the org.springframework.boot plugin from 4.0.6 to 4.1.1 (libraries stayed on 4.0.6 until 2.4.9)
- Updated Gradle wrapper from 9.5.0 to 9.7.1
- Updated org.openrewrite.rewrite from 7.32.1 to 7.39.0
- Updated org.openrewrite.recipe:rewrite-static-analysis
- Updated org.openrewrite.recipe:rewrite-testing-frameworks
- Updated actions/checkout from 6 to 7, actions/setup-node from 6 to 7, actions/setup-java from 5 to 6.0.0
- Updated next and other npm dependencies in /comic-hub

## [2.4.6] - 2026-05-09
### Added
- Freefall downloader and a pipeline for strip-number (indexed) comics, with configurable batch job parameters
- Date-column grid reader at `/read` showing every comic for one date; the single-strip reader is now a secondary view
- Reader mode: full-screen reader with infinite scroll on desktop, snap-swipe on mobile, pinch-to-zoom, date picker, reading list drawer and last-read tracking
- GraphQL `randomStrip` query, `Comic.stripWindow` field and `ComicStrip` `width`/`height`
- `UserAgentService` shared by the downloaders
- `utils/prod-build-and-run.sh` with pre-flight gates, health polling and auto-rollback, and a versioned `utils/prod/docker-compose.yml`
- comic-hub `/api/health` endpoint

### Changed
- GoComics downloads are throttled (8–20 s between requests) and each source downloads on its own thread
- Batch log files are named `{jobName}-{date}-{hash}.log`
- Semantic z-index tokens in comic-hub, with a test that rejects numeric z-index classes
- Shared comic-hub UI components (`ImageWithFallback`, `EmptyState`, date utils)
- Persisted timestamps use `OffsetDateTime`/`Instant` (legacy offset-less values still load as UTC); domain DTOs use Gson instead of Jackson
- Removed Jackson BOM overrides now that Spring Boot bundles them

### Fixed
- `ComicDownloadJob` did nothing on every run after the first one since container start (missing `@StepScope` on the date reader)
- Job parameters from GraphQL triggers were discarded by `RunIdIncrementer`
- Indexed comic backfill couldn't start before the first strip was downloaded
- comic-api and comic-hub Docker health checks (missing `wget`, Next.js binding to the container IP, busybox `wget` preferring IPv6)
- Crash when `NEXT_PUBLIC_GRAPHQL_ENDPOINT` is unset
- Mermaid diagrams not rendering on GitHub

### Security
- Containers run as non-root users; comic-api uses a JRE instead of a JDK image
- Security headers (HSTS, X-Frame-Options, etc.) in the Next.js config
- `/actuator/health` open without auth for Docker health checks; mail health indicator disabled
- Updated org.springframework.boot from 4.0.3 to 4.0.6
- Updated Gradle wrapper from 9.4.0 to 9.5.0
- Updated Lombok 1.18.44, Jsoup 1.22.1, Selenium 4.41.0, TwelveMonkeys 3.13.1, Checkstyle 13.3.0, JaCoCo 0.8.14
- Updated org.openrewrite.rewrite from 7.28.1 to 7.32.1
- Updated org.openrewrite.recipe:rewrite-static-analysis
- Updated org.openrewrite.recipe:rewrite-testing-frameworks

## [2.4.5] - 2026-03-19
### Added
- OPERATOR role with read-only operational access
- Branch coverage tests to meet 90% threshold

### Changed
- Restructured docs/ into api/design/storage layout with accuracy fixes
- Refreshed README with marketing-focused copy and feature highlights

### Fixed
- Expired JWT returning FORBIDDEN instead of UNAUTHORIZED
- Replaced brittle message-string auth checks with structured extension checks

### Security
- Locked down unauthenticated GraphQL endpoints

## [2.4.4] - 2026-03-17
### Added
- Batch jobs admin screen with runtime scheduler control
- Retrieval status GraphQL layer with security enforcement
- JaCoCo coverage enforcement with dead code removal

### Changed
- Upgraded Jackson/Spring Boot and cleaned up Gradle configuration
- Strengthened weak frontend tests

### Fixed
- Batch job UI tooltip, timezone conversion, and MDC log file placement
- AvatarBackfillJob wiring and admin-only permission enforcement

### Security
- Updated org.openrewrite.rewrite from 7.28.0 to 7.28.1
- Updated org.openrewrite.recipe:rewrite-static-analysis
- Updated org.openrewrite.recipe:rewrite-testing-frameworks
- Updated next in /comic-hub

## [2.4.3] - 2026-03-15
### Added
- Metrics page with GraphQL metrics layer
- CONTRIBUTING.md, CODE_OF_CONDUCT.md, SECURITY.md

### Security
- Updated undici in /comic-hub

## [2.4.2] - 2026-03-11
### Security
- Updated org.springframework.boot from 4.0.2 to 4.0.3
- Updated Gradle wrapper from 9.3.1 to 9.4.0
- Updated com.graphql-java:graphql-java-extended-scalars from 22.0 to 24.0
- Updated org.openrewrite.rewrite from 7.27.0 to 7.28.0
- Updated org.openrewrite.recipe:rewrite-static-analysis
- Updated org.openrewrite.recipe:rewrite-testing-frameworks
- Updated hono in /comic-hub
- Updated immutable in /comic-hub

## [2.4.1] - 2026-03-05
### Security
- Updated OpenRewrite static-analysis from 2.1.1 to 2.28.0
- Updated Gradle wrapper from 9.3.0 to 9.3.1
- Updated OpenRewrite rewrite from 7.25.0 to 7.27.0
- Updated com.graphql-java:graphql-java-extended-scalars from 22.0 to 24.0
- Various npm dependency bumps

## [2.4.0] - 2026-02-28
### Added
- Next.js 16 frontend (comic-hub) replacing Angular — React 19, TypeScript 5, TanStack Query v5, Zustand, Tailwind CSS 4, Radix UI/shadcn
- GraphQL API layer with custom scalar types (Date, DateTime, JSON)
- Server-side GraphQL proxy with httpOnly cookie authentication

### Changed
- Updated Spring Boot from 4.0.1 to 4.0.2
- Updated Gradle wrapper from 8.14 to 9.3.0

### Removed
- Angular comic-web frontend (deprecated in favor of comic-hub)
- Deprecated REST controllers (AuthController, BatchJobController, HealthController, MetricsController, PreferenceController, RetrievalStatusController, UpdateController, UserController)
- comics-server module

### Security
- Updated actions/upload-artifact from 6 to 7
- Updated org.openrewrite.rewrite from 7.23.0 to 7.25.0
- Updated org.assertj:assertj-core from 3.27.6 to 3.27.7
- Updated org.openrewrite.recipe:rewrite-testing-frameworks
- Various npm bumps (minimatch, rollup, hono, qs)

## [2.3.1] - 2026-01-11
### Added
- Source-specific rate limiting for download sources
- Timing instrumentation for cold-start performance visibility

### Changed
- Migrated Angular 19 → 21 with Vitest and zoneless change detection
- Eliminated MetricsUpdateJob in favor of event-driven persistence
- Migrated Spring Batch APIs to non-deprecated versions

### Fixed
- Navigation cache bug causing stale page state
- @StepScope added to defer findMissingStrips until job execution
- Task scheduling issues

### Security
- Updated actions/upload-artifact from 5 to 6
- Updated org.openrewrite.recipe:rewrite-testing-frameworks
- Updated org.openrewrite.rewrite from 6.26.0 to 7.23.0

## [2.3.0] - 2025-12-29
### Changed
- Updated Spring Boot from 3.5.7 to 4.0.x
- Migrated JUnit assertions to AssertJ via OpenRewrite recipes
- Removed deprecated code and enforced checkstyle

### Fixed
- Navigation cache bug (BUG-NAV-1)
- PageUp/PageDown scroll alignment (BUG-UI-1)
- Cache staleness and error accumulation issues

### Security
- Updated actions/checkout from 4 to 6
- Updated actions/upload-artifact from 4 to 5
- Updated actions/setup-node from 4 to 6
- Updated com.github.ben-manes.caffeine:caffeine from 3.2.2 to 3.2.3

## [2.2.0] - 2025-10-27
### Added
- Comprehensive image validation service (3-layer pipeline: format validation, hash-based dedup, color analysis)
- GitHub Actions workflow for Angular CI
- Null-safety checks for comics without source information
- Configurable Chrome headless mode via application properties

### Changed
- Upgraded comic-web to Angular 19.2 with modern tooling
- UI refreshed with glassmorphism design
- Batch job reorganization and tracking validation

### Fixed
- Spring Batch bean conflict in production environment
- All test failures after Angular 19 upgrade

### Security
- Updated org.springframework.boot from 3.4.5 to 3.5.7
- Updated org.seleniumhq.selenium:selenium-java from 4.11.0 to 4.38.0
- Updated org.springdoc:springdoc-openapi-starter-webmvc-ui
- Updated com.github.ben-manes.caffeine:caffeine from 3.1.8 to 3.2.2

## [2.1.0] - 2025-10-23
### Added
- Spring Batch for comic retrieval jobs (ComicDownloadJob, ComicBackfillJob, AvatarBackfillJob, ImageMetadataBackfillJob, MetricsArchiveJob, RetrievalRecordPurgeJob)

### Changed
- 10-phase modular refactoring: monolith decomposed into comic-common, comic-metrics, comic-engine, comic-api
- ComicCacher delegated to ComicManagementFacade
- Renamed CacheUtils → AccessMetricsCollector, ImageCacheStatsUpdater → StorageMetricsCollector
- Renamed ComicAPI → comic-api for consistent module naming
- Removed on-demand download infrastructure (CacheMissEvent)

### Fixed
- GoComics CSS selectors updated for site changes
- Spring Batch integration and compilation fixes

### Security
- Updated com.google.guava:guava from 33.4.6-jre to 33.5.0-jre
- Updated org.projectlombok:lombok from 1.18.34 to 1.18.42
- Updated com.fasterxml.jackson:jackson-bom from 2.18.3 to 2.20.0
- Updated org.jsoup:jsoup from 1.18.1 to 1.21.2

## [2.0.3] - 2025-05-22
### Added
- Enhanced API documentation and updated user model
- Username uniqueness check during registration
- Postman collection and environment for API testing
- Null name validation and improved error handling in GlobalExceptionHandler
- Health check endpoint and related services
- Daily reconciliation scheduling with unit tests
- Task execution tracking to ensure operations run once per day
- OpenAPI documentation with Swagger UI
- OS-specific cache path handling
- Accessibility improvements with ARIA attributes and keyboard navigation
- Loading indicators and signal-based state management (ComicStateService)

### Changed
- Restructured codebase into core, api, infrastructure, common domains
- Refactored ComicService to use signals and modern RxJS patterns
- Converted app to standalone components with modern bootstrapping
- Upgraded Angular through v17 → v18, including Material, CDK, and ESLint
- Updated to Java 21 and modernized Java codebase
- Improved JaCoCo configuration with exclusion patterns
- Optimized build configuration with modern bundling

### Fixed
- GoComics caching
- SpringDoc OpenAPI compatibility with Spring Boot 3.4.5
- Spring Boot dependency conflicts with JWT and OpenAPI libraries
- StartupReconciler to respect enabled property
- Profile handling for API documentation generation

### Security
- Updated org.springdoc:springdoc-openapi-starter-webmvc-ui to 2.8.8
- Updated org.jsoup:jsoup from 1.18.1 to 1.20.1
- Updated com.google.code.gson:gson from 2.11.0 to 2.13.1

## [2.0.2] - 2025-03-31
### Security
- Updated com.google.guava:guava from 33.3.1-jre to 33.4.6-jre

## [2.0.1] - 2025-03-24
### Security
- Updated org.springframework.boot from 3.3.5 to 3.4.4
- Updated com.coditory.integration-test from 2.0.3 to 2.2.5

## [2.0.0] - 2022-09
### Added
- Introduced Lombok
- Switched junit4 to junit5
- Switched ascii-docs to swagger-ui

### Changed
- Updated Angular from 7.2.3 to 14.2.3
- Split the docker container into separate Backend and frontend containers
- Updated Java 8 to Java 11
- Updated Spring 2.5 to 2.7
- Split apart unit tests and integration testing

## [1.2.0] - 2019-11-10
### Added
- Background to main page
- Several new comics:
  - Luann
  - CalvinAndHobbes
  - Pickles
  - Frank-And-Ernest
  - ScaryGary
  - Beetle Bailey
  - Dustin
  - Hagar
  - Mother Goose & Grimm
  - Sherman's Lagoon
  - Zits

## [1.1.0] - 2019-11-09
### Added
- Support for KingFeatures
- BabyBlues comic
- Support to Reconcile CacherBootstrapConfig and ComicConfig

### Changed
- Updated API documentation for previously undocumented methods

### Deprecated
- Minimum Security comic

## [1.0.0] - 2019
### Added
- Statistics about the Images cached in each top-level comics cache directory to speed up retrieval

## [0.2.0]
### Added
- Initial REST api exposing method /comics/v1/list
- File maintenance for comics.json in ComicCacher

## [0.1.0] - Initial Version
### Added
- Caching support for GoComics
