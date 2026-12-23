# ComicCacher Documentation

## Getting Started

| Document | Description |
|----------|-------------|
| [@~/docs/running.md](running.md) | Build and run it, in containers or from source, and set up the first admin |
| [@~/docs/sources.md](sources.md) | The sites comics can be downloaded from |

## API Reference

GraphQL-first API with JWT authentication, three roles (USER, OPERATOR, ADMIN; OPERATOR is only assigned by hand, see [Roles](api/overview.md#roles)), and a few REST endpoints for images, health checks and dev-to-prod promotion.

| Document | Description |
|----------|-------------|
| [@~/docs/api/overview.md](api/overview.md) | Architecture, auth model, scalars, pagination, error handling |
| [@~/docs/api/comics.md](api/comics.md) | Comic queries, mutations, and REST image endpoints |
| [@~/docs/api/sources.md](api/sources.md) | Comic sources, their catalogs, and the Sources page's actions |
| [@~/docs/api/auth.md](api/auth.md) | Registration, login, JWT lifecycle |
| [@~/docs/api/users.md](api/users.md) | Profile management and display preferences |
| [@~/docs/api/batch-jobs.md](api/batch-jobs.md) | Job execution, scheduling, and log queries |
| [@~/docs/api/retrieval-status.md](api/retrieval-status.md) | Download tracking and history |
| [@~/docs/api/metrics.md](api/metrics.md) | Storage and access metrics |
| [@~/docs/api/health.md](api/health.md) | Health check and error codes |
| [@~/docs/api/promotion.md](api/promotion.md) | The endpoints dev serves for promoting strips to prod |

## Design

Architecture decisions, data flows, and internal patterns.

| Document | Description |
|----------|-------------|
| [@~/docs/design/architecture.md](design/architecture.md) | Module graph, key classes, facade pattern |
| [@~/docs/design/download-pipeline.md](design/download-pipeline.md) | End-to-end download, validate, dedup, store flow |
| [@~/docs/design/downloader-strategies.md](design/downloader-strategies.md) | Strategy hierarchy, daily vs. indexed comics, adding new sources |
| [@~/docs/design/source-catalog.md](design/source-catalog.md) | `ComicSource`, source catalogs, thumbnails, start dates, visibility |
| [@~/docs/design/batch-jobs.md](design/batch-jobs.md) | Scheduler framework, job configs, execution tracking |
| [@~/docs/design/image-validation.md](design/image-validation.md) | 3-layer validation, dedup, and analysis pipeline |
| [@~/docs/design/adding-batch-jobs.md](design/adding-batch-jobs.md) | Developer guide for new job creation |
| [@~/docs/design/comic-hub-data.md](design/comic-hub-data.md) | Comics Hub: API calls, tokens and cookies, prefetching and streaming |
| [@~/docs/design/comic-hub-ui.md](design/comic-hub-ui.md) | Comics Hub: layout, theme, images, z-index, error pages |

## Storage

File-based persistence layer on NFS.

| Document | Description |
|----------|-------------|
| [@~/docs/storage/overview.md](storage/overview.md) | Directory layout, naming conventions, atomic writes |
| [@~/docs/storage/configuration-files.md](storage/configuration-files.md) | comics.json, users.json, preferences.json |
| [@~/docs/storage/operational-state.md](storage/operational-state.md) | Batch executions, retrieval status, scheduler and backfill state, source catalogs, metrics |
| [@~/docs/storage/comic-data.md](storage/comic-data.md) | Strip images, date indexes, hash caches, metadata sidecars |

## Development

Conventions and tools for working on the code. [CLAUDE.md](../CLAUDE.md) has the short version of each.

| Document | Description |
|----------|-------------|
| [@~/docs/development/time-handling.md](development/time-handling.md) | Zones, clocks, date types and wire formats |
| [@~/docs/development/logging.md](development/logging.md) | Log levels, context, request timing, what never to log |
| [@~/docs/development/scripts.md](development/scripts.md) | What each script in `utils/` does |
