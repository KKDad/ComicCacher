# Comic Metrics Coding Standards

Cache and storage metrics. Tracks comic access counts, and storage use. Persists event-driven to JSON in the comics cache directory. Defers to [@~/comic-api/CLAUDE.md](../comic-api/CLAUDE.md) for cross-cutting Java standards.

## Module Layout

| Package | Purpose |
|---------|---------|
| `metrics.collector` | Collectors that observe events from comic-api / comic-engine and update in-memory counters |
| `metrics.service` | Aggregation and query services |
| `metrics.repository` | JSON-backed persistence for metrics state |
| `metrics.dto` | Metric DTOs (use Lombok per project standard) |
| `metrics.config` | Properties classes and Spring config |

## Persistence Model

- Metrics live in JSON files under `${comics.cache.location}` (`access-metrics.json`, daily snapshots in `metrics-history/`).
- Persistence is **event-driven**, not scheduled. The `comics.metrics.persist-threshold` property (default 50) controls how many access events buffer before a flush.
- Storage metrics are an in-memory scan of the cache (`StorageMetricsCollector`), one pass that reads each image's size once. `StorageMetricsWarmup` runs the first scan in the background at startup (`comics.metrics.warm-on-startup`, default true; off in the integration tests). Until it finishes, `buildCombinedMetrics()` serves the latest `metrics-history/` snapshot instead of blocking a request on a scan of the NFS cache. `MetricsArchiveJob` rescans before each daily snapshot.
- Color-detection sampling is configurable: `comics.metrics.color-detection.sample-percentage` (default 5.0) — percentage of pixels sampled to classify B&W vs color. It lives in `MetricsProperties`, but the sampling itself is `ImageAnalysisService` in comic-engine.

## Standards

- DTOs use Lombok (`@Builder`, `@Getter`, `@Setter`, etc.) when mutable or persisted with Gson. Records are fine for immutable values (see the Modern Java rules in comic-api/CLAUDE.md).
- Counters and aggregates are in-memory primitives or `LongAdder`/`AtomicLong` — never raw `int`/`long` for shared state.
- Read paths must be safe under concurrent updates from collectors.
- All on-disk metric files use Gson via `GsonUtils` and the project's standard adapters.

## Metrics Pipeline (intentional design)

Metrics surface only through GraphQL queries and JSON files on disk. **This is the intentional design** — ComicCacher is a single-tenant home-server app and does not run a Micrometer / Prometheus / OpenTelemetry pipeline. Don't add one without a concrete operator need; the JSON-on-disk approach is sufficient and matches the rest of the storage model.
