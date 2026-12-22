# ComicCacher TODO

## Backfill single-comic sources quickly, then stop

- Goal: a source that carries one comic (xkcd, Questionable Content, Freefall, Kevin and Kell, Penny Arcade) gets its whole archive in 1–3 days. After that it is recorded as complete and never backfilled again
- Why it's slow now:
  - A numbered comic gets at most `max-consecutive-failures` (3) strips per run, whatever `max-per-run` says, because the scan counts strips it hasn't tried yet as failures. At 7 runs a day that is 21 strips: about 160 days for xkcd (3,340 strips) and 280 for Questionable Content (about 5,900)
  - Kevin and Kell and Penny Arcade have the same limit on older strips, and also stop at `max-days-back=365`
  - `delay-between-comics-ms` (10 s) is added on top of each source's own throttle
- Why it never finishes: `BackfillStateService` only learns from dates, not strip numbers. A strip that can't be stored (xkcd #404 and the interactive ones, or a Questionable Content strip whose date is already taken) is retried on every run. Three of those in a row block everything older
- Review the whole backfill first (`ComicBackfillService`, `BackfillStateService`, `ComicBackfillJobConfig`), then:
  - Count only real failures towards the consecutive limit, and let the per-source budget decide how many strips a run takes
  - Give single-comic sources a higher budget and no `max-days-back`. Keep each source's throttle, Kevin and Kell's 10 s crawl delay, and stopping on a 429 or repeated 403s
  - Don't let a long archive run hold up the other sources' recent strips: a run that would overlap one in progress isn't launched
  - Record given-up strip numbers in `backfill-state.json`, as for dates
- Make it adaptive: record per comic whether its archive is complete (every strip back to the first is stored or given up)
  - Skip the history scan for a complete comic, with no disk checks or web requests. Still check the recent days, so a missed daily download is filled in
  - Decide whether given-up strips in a complete archive are still retried after `retry-given-up-after-days` (30)
  - Reopen it when the comic's start moves earlier, its stored strips are deleted, or an admin runs the job with `resetState=true`
  - Show the state (complete, or strips left) on the Sources page
- Prod only copies the last 7 days from dev, so dev and prod would each download the full archive. Consider letting `PromoteFromDevJob` copy a completed archive instead
- Priority: Medium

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

## Renaming a comic hides its strips

- A comic's folder is named after it, so a renamed comic looks in a new, empty folder. Its strips stay in the old one, and renaming it back brings them back
- Either move the folder as part of the rename, with downloads of that comic held off while it moves, or store the folder name on the comic so a rename never affects it. The second needs no move, but existing comics need the field filled in
- Until then, don't rename a comic that has strips
- Priority: Medium

## Remove a deleted comic from everyone's favorites and reading positions

- Deleting a comic leaves its id in `preferences.json`. A new comic gets the highest id plus one, so after the newest comic is deleted, the next one added takes its id and its place in people's favorites
- Remove the id from every user's preferences on delete, or never reuse an id
- Priority: Medium

## Sign-in follow-ups

- "Keep me signed in" lasts 24 hours without a visit, not the 7 days of its cookie, because `jwt.refresh-expiration` is 24 hours. Decide which is right and set both to it
- Registering a username that's taken shows a general error. Say that it's taken
- Priority: Low

## Bugs found testing 2.7.3 on dev

All of these were in 2.7.2 too.

- **The API doesn't check a new account's details.** Only the sign-up form has rules for the username, password and email, so a direct `register` call can skip them. Check them in the API as well, and see whether `updateProfile`, `updatePassword` and `resetPassword` need the same
  - Priority: Medium
- **Favorites and reading positions accept a comic that doesn't exist.** `addFavorite` and `updateLastRead` save any id (`PreferenceConfigWriter`). Return `COMIC_NOT_FOUND` instead, also for a hidden comic the user can't see. Related to "Remove a deleted comic from everyone's favorites and reading positions"
  - Priority: Medium
- **A comic with no strips adds errors to every comic list.** `firstStrip` and `lastStrip` return a strip without a date, which the schema doesn't allow, so GraphQL reports an error for each one. The list still loads. Return null for both when there is no strip (`ComicResolver.toComicStrip`). On dev it's Bloom County Continues
  - Priority: Low
- **A password reset logs an error when mail isn't set up.** `spring.mail.host` is present but empty, so Spring still creates a mail sender. `GmailMailService` then tries to send and logs an ERROR with a stack trace, instead of its "Mail not configured" warning
  - Priority: Low
- **A bad date or id in an image address logs a stack trace.** It's expected bad input, so it should be one WARN line. `GlobalExceptionHandler.handleTypeMismatchException` passes the exception to the logger
  - Priority: Low
- **The comic page's browser title lacks "· Comics Hub".** The `Library` title in `comics/layout.tsx` stops the site's title template from reaching the pages below it. An unknown comic's page is also titled "Library"
  - Priority: Low
- **The Retrieval Status search can lose letters.** The box shows the search text from the page address, which updates a moment after each key. Letters arriving with no gap were lost ("zits" became "s"), but typing at 60 ms a key or slower was fine. Keep the text in the component and copy it to the address
  - Priority: Low

**To check, may not be a bug**

- **GoComics may only offer about the last month of strips.** On dev, all five strips aged 32 days or more were unavailable, while strips up to 12 days old downloaded. Backfill looks 730 days back (`batch.comic-backfill.sources.gocomics.max-days-back`), so it may spend its runs on strips it can't get. Find the real limit, then lower the setting if it holds
  - Priority: Low

## Merge the pass-through user and preference classes

- `JsonUserService` mostly passes calls on to `UserConfigWriter`, and preferences have the same layers. One class for each would do. Decide this along with their interfaces (see the next entry)
- `UserConfigWriterTest` and `PreferenceConfigWriterTest` test a subclass that has its own copy of the logic, so they cover little of the real code. Rewrite them against the real classes
- Priority: Low

## Review the interfaces with one implementation

- 15 interfaces have a single implementation. Our rule is concrete classes until a second one exists, but some of these may get one, so decide each case rather than removing them all
- **Needed for now:** `ComicConfigurationService` and `RetrievalStatusService`. comic-engine uses them, but comic-api implements them, and comic-engine can't depend on comic-api
- **Interface and implementation in different modules, but both within reach of every caller:** `AnalysisService`, `ComicStorageFacade`, `DuplicateValidationService`, `RetrievalStatusRepository`, `ValidationService`
- **Both in the same module:** `AuthService`, `ConfigurationFacade`, `DownloaderFacade`, `HealthService`, `InspectorService`, `MailService`, `PreferenceService`, `UserService`
- For each: keep it if a second implementation is planned, and say which here. Otherwise use the class directly
- `DailyComicDownloaderStrategy` and `IndexedComicDownloaderStrategy` stay: they tell the two kinds of source apart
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
- **Saturday Morning Breakfast Cereal (SMBC)** — https://www.smbc-comics.com. Daily humor about science and philosophy
  - Newer strips are at a title (`/comic/math-6`), older ones at a date (`/comic/2002-09-05`). Follow the previous/next links or `/comic/archive`, as a date alone doesn't give the URL
- **Schlock Mercenary** — https://www.schlockmercenary.com. Science fiction, daily from 2000-06-12 until it ended in July 2020
  - One page per date (`/{yyyy-MM-dd}`). The archive never grows, so it needs one full backfill and no daily download (see "Backfill single-comic sources quickly, then stop")
- **Wilde Life** — https://www.wildelifecomic.com. Supernatural slice of life
  - Numbered pages (`/comic/1687`), like xkcd
- **Girls with Slingshots** — https://www.girlswithslingshots.com. Slice of life. The story ended in 2015, and the site is posting it again with new comments
  - Pages are at a title that includes the number (`/comic/gws-chaser-1061`). Decide whether to take the original run, the repeats or both
- **Cyanide & Happiness** — https://explosm.net. Dark humor
  - Pages are at a title (`/comics/hows-your-day`), and `/comics/latest` is the newest. 
- **ArcaMax** — https://www.arcamax.com/comics. A syndicate site with about 95 comics, including Garfield, Beetle Bailey and The Family Circus. Dilbert isn't listed
  - Many of them are on GoComics or Comics Kingdom already. Compare its list with our catalogs, and add it only if it has comics we can't get there
- **Sarah's Scribbles** — https://sarahcandersen.com. Its robots.txt forbids all crawling, so don't download from its own site. Look for it in the GoComics catalog on the Sources page instead. ArcaMax lists it too
- **Oglaf** — https://www.oglaf.com. Fantasy comedy, mostly adults only. Decide who should be able to see it first: every enabled comic is shown to everyone
  - Pages are at a title (`/society/`), with a list at `/archive/`. 
- **The Oatmeal** — https://theoatmeal.com. Long comics and infographics with no fixed schedule. Many are several images on one page, and we store one image per date

