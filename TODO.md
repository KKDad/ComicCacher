# ComicCacher TODO

## Show a batch job's log while it's running

- "View Logs" on a RUNNING execution says "No logs available for this execution". The per-execution file (`batch-logs/{jobName}/{jobName}-{date}-{hash}.log`) is written from the start banner on, but `JsonBatchExecutionTracker` only records `logFileName` in `afterJob`. Until the job ends, `batchJobLog` finds no file name and returns null
- Record `logFileName` in the STARTED entry `beforeJob` writes (the name is already chosen there for the `batchLogPath` MDC key), and keep it when `afterJob` updates the entry in place
- `LogViewer` fetches once when it opens. While the execution is `STARTED`/`STARTING`, poll `GetBatchJobLog` (3s, like the batch-jobs page's `refetchInterval`), stop once it finishes, follow the tail unless the user has scrolled up or is searching, and show a "Running…" marker in the header
- `batchJobLog` returns the whole file each time. Fine for today's sizes; if a long backfill log makes polling heavy, add an offset argument and return only the new bytes
- Check that lines from the per-source download pool and the manual-launch executor (both use `MdcTaskDecorator`) reach the file mid-run, not only the job thread's. Add tests: tracker writes `logFileName` on start, resolver returns a partial log, viewer polls only while running
- Priority: Medium-High. Today the only way to watch a long run (backfill, a manual retrieval) is `utils/logs.sh` on the host, and the data is already on disk

## Fetch page data on the server instead of after hydration

- Most signed-in pages are `'use client'` and fetch through TanStack Query after the JavaScript loads: `comics`, `comics/[id]`, `metrics`, `retrieval-status`, `batch-jobs`, `preferences`, `sources`, `read` and `comics/[id]/read` (the dashboard home is a server page that renders only `DashboardClient`). A first load goes HTML with skeleton → JS → `/api/graphql` → backend, one step after another, and `loading.tsx` only covers `getSession()`
- This goes against "server components by default" in `comic-hub/CLAUDE.md`
- Fix without losing the client cache: make each `page.tsx` a server component that prefetches its queries with `serverGraphql()` into a `QueryClient` and wraps the existing client component in `<HydrationBoundary state={dehydrate(queryClient)}>` (TanStack's Next.js App Router pattern). Start with the reader (`comics/[id]/read`: strip image is the LCP) and the dashboard home
- Read `params` and `searchParams` from the page props (they're Promises in Next 16) instead of `useParams()` / `useSearchParams()` in the page. Where a client component still needs `useSearchParams()`, wrap it in `<Suspense>` as the `use-search-params` docs recommend (`comics/page.tsx` and `read/page.tsx` don't today)
- `proxy.ts` (#397) already refreshes an expired access token before the render, so server fetches get a usable token
- First step: measure the reader's and the dashboard's first load (LCP, and the `graphql … in …ms` lines), to see whether the extra round trip is worth removing
- Priority: Medium. Scope the first pass to the reader and the dashboard home

## Retry a strip from the retrieval-status page

- The retrieval-status page shows which strips are missing and why, but fixing one means waiting for the next run or a backfill
- Add an ADMIN mutation `retryComicRetrieval(comicId, date)`, queued like `fetchComicAvatar`, that calls `ComicManagementFacade.downloadComicForDate` and the usual save path, and a retry button on missing cells and in the comic's drawer
- Priority: Medium. Deferred from the retrieval-status rework

## Keep attempt history in retrieval records

- `retrieval-status.json` keeps one record per comic and date, and a retry replaces it, so a strip that took three tries looks like one clean success. The retrieval-status grid can only mark a strip "recovered" while its record still says it failed
- Add an `attempts` count and the first failure (status, time) to `ComicRetrievalRecord`, kept when a later attempt replaces the record, and show them in the drawer
- Priority: Low. Deferred from the retrieval-status rework

## Log server errors and show the error digest

- `error.tsx` and `global-error.tsx` only `console.error` in the browser. When a server render fails, the user sees a generic page and the `comics-ui` log has nothing to match it to
- Add `instrumentation.ts` with `onRequestError` to log server render and route handler errors with the path and route (Next's instrumentation guide), in the same one-line style as the API logs
- Show `error.digest` on the error pages ("Error reference: …") so a user report can be matched to the log line. Pairs with "Add timing metrics to diagnose slow page loads" and the comiccacher-logs frontend check
- Priority: Medium-High. Small change. The comiccacher-logs frontend check now reads the `comics-ui` log, but a server render error only shows there as Next's `⨯` line with no path or request id, so it can only be matched to the API log by time

## Share server lookups within a request

- Next's data-security guide wraps the current-user lookup in React `cache()` so every layout, page and `generateMetadata` in a render shares one call. `getSession()` (`lib/auth/session.ts`) and `comicTitle()` (`lib/comic-title.ts`) aren't wrapped
- `DashboardClient` runs `useGetMeQuery()` only for `displayName`, which the server layout already put in `UserContext`. Use `useUser()` instead and drop the extra request
- Once pages prefetch on the server (above), `comicTitle()` and the page both fetch `GetComic`; put them behind one `cache()`d `getComic(id)`
- Priority: Low

## Investigate why `rewriteRun` rewrites files on a clean master

- On master at 0e8c3b8, `./gradlew rewriteRun` changed about 55 files nobody had touched, mostly moving imports (e.g. `java.time.Instant` from above the Lombok imports to below them in `JwtTokenDto`). CLAUDE.md lists it as the auto-fix for imports and formatting, so every run drags unrelated files into a change and they have to be reverted by hand
- Find out whether the OpenRewrite import-order recipe disagrees with checkstyle's import rule, or master was formatted another way. Then either align the recipe with checkstyle and run it once over the whole tree in its own PR, or change CLAUDE.md to stop recommending it
- Priority: Medium. Cheap to look into, and it bites every change that follows the documented workflow

## Flow the batch-job cards into the gap when one is expanded

- On `/batch-jobs`, expanding a card leaves empty space beside it, because the cards sit in a grid (`grid-cols-[repeat(auto-fill,…)] items-start`) whose rows are as tall as their tallest card
- Don't use CSS columns: they rebalance when a card's height changes, so cards would jump between columns on every expand. One flex column per grid column keeps them in place
- Priority: Low. Cosmetic, and only admins see the page

## Generate missing transcripts with an LLM

- Most strips have no transcript: only Freefall and older xkcd strips supply one. Transcripts make strips searchable and readable with a screen reader
- Send strips that have no transcript to a vision-capable LLM (e.g. Claude through the Anthropic API) and store the text it writes as the transcript
  - Mark it as generated in `ImageMetadata` / the sidecar (e.g. `transcriptSource: SOURCE | GENERATED`), so a source transcript always wins and the UI can label generated ones
  - Keep a fixed transcript format (speaker: line, one panel per paragraph) in the prompt
- Run it as a batch job:
  - newest strips first, with a per-run and per-day cap to bound the cost
  - skip strips that fail or that the model can't read, and remember them, like the backfill's give-ups
  - the API key comes from an environment variable, never logged; the job is off when it isn't set
- First step: try it on a sample of comics and check the per-strip cost and the transcript quality. Design the job only if both are good
- Priority: Low until the sample is done

## Add a Content-Security-Policy

- `next.config.ts` sends no `Content-Security-Policy`. Add one following Next's Content Security Policy guide. The inline theme script needs a nonce (set in the existing `proxy.ts`, whose matcher already covers every page) or a hash
- Priority: Low

## Download Failure Notifications

- Alert when a comic hasn't had a new strip on disk for N days
- Base it on the files, not the retrieval status: the Mother Goose & Grimm bug went unnoticed for eight months because the status said `SUCCESS`
- Could be webhook, email, or in-app notification
- Priority: Low

# Additional Source Ideas

- **Sinfest** — https://www.sinfest.net (redirects to `sinfest.xyz`). **On hold:** its recent content isn't something we want to carry. The old strips were good, so an archive that stops at a cutoff date is an option
  - Daily; `btphp/comics/{yyyy-MM-dd}.jpg`, image only like Kevin and Kell (`KevinAndKellDownloaderStrategy`)
  - robots.txt: `Crawl-delay: 10`
- **Penny Arcade** — https://www.penny-arcade.com/comic
  - Mon/Wed/Fri. `/comic/{yyyy}/{MM}/{dd}` redirects to the strip's page, and answers 404 when there is none
  - Full image in `og:image` (the page shows panels)
