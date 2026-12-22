# ComicCacher TODO

## Fetch page data on the server instead of after hydration

- Most signed-in pages are `'use client'` and fetch through TanStack Query after the JavaScript loads: `comics`, `comics/[id]`, `metrics`, `retrieval-status`, `batch-jobs`, `preferences`, `sources`, `read` and `comics/[id]/read` (the dashboard home is a server page that renders only `DashboardClient`). A first load goes HTML with skeleton → JS → `/api/graphql` → backend, one step after another, and `loading.tsx` only covers `getSession()`
- This goes against "server components by default" in `comic-hub/CLAUDE.md`
- Fix without losing the client cache: make each `page.tsx` a server component that prefetches its queries with `serverGraphql()` into a `QueryClient` and wraps the existing client component in `<HydrationBoundary state={dehydrate(queryClient)}>` (TanStack's Next.js App Router pattern). Start with the reader (`comics/[id]/read`: strip image is the LCP) and the dashboard home
- Read `params` and `searchParams` from the page props (they're Promises in Next 16) instead of `useParams()` / `useSearchParams()` in the page. Where a client component still needs `useSearchParams()`, wrap it in `<Suspense>` as the `use-search-params` docs recommend (`comics/page.tsx` and `read/page.tsx` don't today)
- `proxy.ts` (#397) already refreshes an expired access token before the render, so server fetches get a usable token
- First step: measure the reader's and the dashboard's first load (LCP, and the `graphql … in …ms` lines), to see whether the extra round trip is worth removing
- Priority: Medium. Scope the first pass to the reader and the dashboard home

## Keep attempt history in retrieval records

- `retrieval-status.json` keeps one record per comic and date, and a retry replaces it, so a strip that took three tries looks like one clean success. The retrieval-status grid can only mark a strip "recovered" while its record still says it failed
- Add an `attempts` count and the first failure (status, time) to `ComicRetrievalRecord`, kept when a later attempt replaces the record, and show them in the drawer
- Priority: Low. Deferred from the retrieval-status rework

## Share server lookups within a request

- Next's data-security guide wraps the current-user lookup in React `cache()` so every layout, page and `generateMetadata` in a render shares one call. `getSession()` (`lib/auth/session.ts`) and `comicTitle()` (`lib/comic-title.ts`) aren't wrapped
- `DashboardClient` runs `useGetMeQuery()` only for `displayName`, which the server layout already put in `UserContext`. Use `useUser()` instead and drop the extra request
- Once pages prefetch on the server (above), `comicTitle()` and the page both fetch `GetComic`; put them behind one `cache()`d `getComic(id)`
- Priority: Low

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

## Stop `next dev` writing `comic-hub/AGENTS.md`

- Running `utils/dev-ui.sh` creates an untracked `comic-hub/AGENTS.md`, and `utils/deploy.sh prod` refuses to run with untracked files
- `agentRules: false` in `next.config.ts` only drops the first note in the file; stopping it also needs `experimental.agentUpgrade: false`
- Dig into both settings before changing them. The first note is already in `comic-hub/CLAUDE.md`
- Priority: Low

## Find a new source for Committed and PCandPixel, or confirm they've ended

- Both are GoComics comics, marked inactive on dev with no strips on disk
- Check whether the authors retired or the strips now publish somewhere else
- Priority: Low

# Additional Source Ideas

- **Ctrl+Alt+Del** — https://cad-comic.com. A favourite to bring back
  - First step: check its URL scheme, publication days, robots.txt and terms

- **Sinfest** — https://www.sinfest.net (redirects to `sinfest.xyz`). **On hold:** its recent content isn't something we want to carry. The old strips were good, so an archive that stops at a cutoff date is an option
  - Daily; `btphp/comics/{yyyy-MM-dd}.jpg`, image only like Kevin and Kell (`KevinAndKellDownloaderStrategy`)
  - robots.txt: `Crawl-delay: 10`
