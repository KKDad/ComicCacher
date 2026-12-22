# ComicCacher TODO

## Fetch `comics` and `read` data on the server

- Both pages still fetch after hydration. Follow the pattern of the dashboard (`prefetchState()`) or the reader (`streamState()`) with `<HydrationBoundary>` (see "Prefetch and hydrate" in `comic-hub/CLAUDE.md`)
- Wrap their `useSearchParams()` in `<Suspense>`, as the `use-search-params` docs recommend
- The operator pages have too few users to be worth converting
- Priority: Low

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

## Rename `GetMe` and review class and function names

- `GetMe` (`comic-hub/src/graphql/operations/auth.graphql`) is a bad name: it doesn't say what it returns. Rename it to say so, e.g. `GetCurrentUser`, then run codegen. Its only caller is `getSession()` in `comic-hub/src/lib/auth/session.ts`
- Decide whether the API's `me` query it calls should be renamed too. That changes the schema, so the API and UI have to deploy in a compatible order
- Then review the other class and function names in every module, backend and frontend. Look for names that are vague, misleading, or inconsistent with their siblings
- List the proposed renames and agree on them first, then make them in small PRs, one module at a time
- Renames must not change persisted JSON field names, Spring Batch job names or config property keys without a migration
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
