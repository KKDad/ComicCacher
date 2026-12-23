# Comic Common Coding Standards

Shared types and contracts. Sits at the bottom of the dependency graph — every other backend module depends on this one. The shared Java standards are in [java.md](../.claude/rules/java.md), which loads with any `.java` file.

## What Lives Here

| Package | Purpose |
|---------|---------|
| `common.dto` | DTOs shared across modules (`Comic`, `ComicConfig`, `ImageDto`, etc.) |
| `common.service` | Service interfaces (no implementations) |
| `common.repository` | Repository interfaces |
| `common.config` | Shared config types and base configuration |
| `common.infrastructure` | Cross-cutting infrastructure types |
| `common.model` | Domain model types |
| `common.util` | Utilities — notably `GsonUtils`, `NfsFileOperations` (atomic writes) and `JsonStateFile` (safe reads of JSON state) |

## What Does NOT Live Here

- **No Spring controllers, resolvers, or `@Component` beans.** This module is type/interface only. Known exceptions: `@ConfigurationProperties` classes (`CacheProperties`, `CaffeineCacheProperties`, `DownloaderProperties`) and `UserAgentService` (`@Service`), which every downloader shares.
- **No Spring Batch jobs.** Those are in `comic-engine`.
- **No business logic.** Implementations belong in the consuming module.
- **No HTTP clients.** Scraping lives in `comic-engine`. The one Jsoup use is `JsoupInspectorService`, a debug helper for dumping page media.

## Stability

This module is the foundation everything else builds on. Treat changes here as breaking-by-default:
- **Adding a field to a DTO:** safe if optional and Gson-tolerant.
- **Renaming a field or changing its type:** breaks every consumer + every JSON file already on disk. Don't do it. Add a new field, deprecate the old one, migrate over multiple releases.
- **Adding a new DTO class:** safe.
- **Removing a class or interface:** breaks consumers. Deprecate first, remove later.

## Serialization

- DTOs intended for JSON-on-disk MUST round-trip through `GsonUtils`. Test the round-trip.
- Which types to use (Lombok or records, Gson adapters, `@SerializedName`) is in [java.md](../.claude/rules/java.md). Dates and times are in [time-handling.md](../docs/development/time-handling.md).
