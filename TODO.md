# ComicCacher TODO

## Full archives from GoComics with a subscription

- GoComics serves only the last 14 days for free. A subscription serves the rest, so chosen comics could get their full archive
- The backfill is ready for it: `GoComicsSource.archiveAvailable()` returning true lets one GoComics comic use the archive strategy while the rest stay on the 14-day window
- Still to do:
  - Check what the subscription's terms allow
  - Sign in, with the credentials from environment variables, never logged. `archiveAvailable()` returns true only when they are set
  - Set `max-per-day` so the archive uses only what the 14-day window leaves over, and stop both for the day after a 429
- For scale: Garfield has about 17,000 strips since 1978. At today's 8-20 s pacing that is about 3 days non-stop, or 12 weeks at 200 a day
- Priority: Low, until there is a subscription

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
- Priority: High

## Add The Oatmeal
- https://theoatmeal.com. The site shows no publication dates, and one comic can be 47 images, which a strip can now have
- Priority: High  

## Review the interfaces with one implementation

- 13 interfaces have a single implementation. Our rule is concrete classes until a second one exists, but some of these may get one, so decide each case rather than removing them all
- **Needed for now:** `ComicConfigurationService` and `RetrievalStatusService`. comic-engine uses them, but comic-api implements them, and comic-engine can't depend on comic-api
- **Interface and implementation in different modules, but both within reach of every caller:** `AnalysisService`, `ComicStorageFacade`, `DuplicateValidationService`, `RetrievalStatusRepository`, `ValidationService`
- **Both in the same module:** `AuthService`, `ConfigurationFacade`, `DownloaderFacade`, `HealthService`, `InspectorService`, `MailService`
- For each: keep it if a second implementation is planned, and say which here. Otherwise use the class directly
- `DailyComicDownloaderStrategy` and `IndexedComicDownloaderStrategy` stay: they tell the two kinds of source apart
- Priority: Low

## Find a new source for Committed and PCandPixel, or confirm they've ended

- Both are GoComics comics, marked inactive on dev with no strips on disk
- Check whether the authors retired or the strips now publish somewhere else
- Priority: Low

# Additional Source Ideas

- **Sinfest** — https://www.sinfest.net (redirects to `sinfest.xyz`). **On hold:** its recent content isn't something we want to carry. The old strips were good, so an archive that stops at a cutoff date is an option
  - Daily; `btphp/comics/{yyyy-MM-dd}.jpg`, image only like Kevin and Kell (`KevinAndKellDownloaderStrategy`)
  - robots.txt: `Crawl-delay: 10`
- **ArcaMax** — https://www.arcamax.com/comics. A syndicate site with about 95 comics, including Garfield, Beetle Bailey and The Family Circus. Can be a 3rd source for as backup for images from oComics or Comics Kingdom.
- **Oglaf** — https://www.oglaf.com. Fantasy comedy, mostly adults only. 
  - Pages are at a title (`/society/`), with a list at `/archive/`. 

## Ruled out

-- **Sarah's Scribbles** (https://sarahcandersen.com): its robots.txt forbids all crawling

