# CLAUDE.md

ComicCacher downloads web comics every morning and serves them through Comics Hub, a reading app. It is a Gradle multi-module backend (Java 25, Spring Boot 4) and a Next.js 16 / React 19 frontend. All data is JSON files and images in one folder on NFS; there is no database.

**This file holds what every session needs.** Its links are plain on purpose, so nothing they point to is loaded up front. Open a linked doc when the task touches its subject, and only then.

## Modules

`comic-api` depends on `comic-engine`, which depends on `comic-metrics`, which depends on `comic-common`. `comic-hub` talks to `comic-api` over GraphQL and REST.

| Module | What it holds |
|--------|---------------|
| `comic-common` | Shared DTOs, service interfaces, config, utilities |
| `comic-metrics` | Cache and storage metrics |
| `comic-engine` | Downloaders (one strategy per source), image pipeline, facades, Spring Batch jobs |
| `comic-api` | GraphQL-first API, REST for images, JWT auth. Roles are USER, OPERATOR and ADMIN; nothing assigns OPERATOR, so admins are the operators |
| `comic-hub` | Comics Hub, the web app. Login tokens stay in httpOnly cookies |

Each module has its own `CLAUDE.md` with its coding standards, which **override this file**. It loads by itself when you work on files in that module. The Java rules all backend modules share, in `.claude/rules/java.md`, load the same way with any `.java` file. Before planning a change to a module you haven't opened yet, read its `CLAUDE.md` first.

## Commands

| Command | Purpose |
|---------|---------|
| `./gradlew :comic-api:bootRun` | Run the API |
| `./gradlew :comic-api:test` | Unit tests |
| `./gradlew :comic-api:integrationTest` | Integration tests |
| `./gradlew clean checkstyleMain checkstyleTest checkstyleIntegration` | Checkstyle (any warning fails the build) |
| `utils/dev-ui.sh` | Comics Hub on http://localhost:3000 against the dev API |
| `cd comic-hub && npm test -- --run` | Comics Hub tests, once |
| `cd comic-hub && npm run codegen` | Regenerate the GraphQL types after a schema or operation change. Commit the result: CI fails if it is out of date |

**Before finishing any task**, run the checks for what you changed:

- **Backend:** `./gradlew clean build testAll`. Both are needed: only `build` runs Checkstyle, and only `testAll` enforces coverage
- **Comics Hub:** in `comic-hub`, `npm run lint`, `npx tsc --noEmit`, `npm run test:coverage -- --run` and `npm run build`
- **Deploy scripts:** `utils/test/run-tests.sh`

## Git Workflow

- **Never commit or push directly to master.** Name branches `feature/description` or `fix/description`, push, and open a PR with `gh pr create`
- **Never add AI attribution** to commits or PRs: no `Co-Authored-By` lines, no "Generated with" lines
- **Stacked PRs:** CI runs only on PRs into master. When the PR below merges, point the next one at master and push to it, so CI runs before it merges

## Updating the Changelog

**Never read all of `CHANGELOG.md`.** It is long, and new entries only ever go in `## [Unreleased]` at the top.

1. Print just that section: `awk '/^## \[/ && ++n == 2 {exit} {print}' CHANGELOG.md`
2. Read the file with `limit: 30` (raise it if the section is longer), then use Edit. Don't rewrite the file
3. Add a bullet under `### Added`, `### Changed`, `### Removed` or `### Fixed`, creating the heading if it's missing. Say what changed for the user, and end with the PR number, `(#123)`, when it's known

To look up an older entry, search for it (`grep -n "keyword" CHANGELOG.md`) and read only the lines around the match. For a release, add `## [x.y.z] - YYYY-MM-DD` under `## [Unreleased]`, so its entries move to the new version.

## Time Handling Rules

- `batch.timezone` (America/Toronto) is the only application zone. Never depend on the JVM's zone, which is UTC in the containers
- "Today" is `LocalDate.now(clock)` with the injected `Clock` bean. Tests pass `Clock.fixed(...)`
- Store instants in UTC as `OffsetDateTime` or `Instant`, never a bare `LocalDateTime`. `LocalDate` is fine for comic dates
- Spring Batch times, JSON adapters, the GraphQL `DateTime` format or the frontend: read [time-handling.md](docs/development/time-handling.md)

## Logging

- ERROR is an unexpected failure someone should look at, with the exception as the last argument. WARN is an expected failure, on one line with no stack trace. INFO is a state change or one summary line per request or job. DEBUG is the rest
- Log each failure once, where it happens
- **Never log** passwords, tokens, Authorization headers or full email addresses (use `LogContext.maskEmail`)
- Log context, request timing, audit lines or reading the logs: read [logging.md](docs/development/logging.md)

## Utility Scripts

**Always use the `utils/` scripts** to run, deploy or inspect ComicCacher, not the equivalent `npm`, `docker` or `ssh` commands: they carry the hosts, ports, Node setup and safety checks. If no script covers a task, add or extend one.

| Script | Purpose |
|--------|---------|
| `utils/dev-ui.sh` | Run Comics Hub locally against the dev API |
| `utils/build.sh <dev\|prod>` | Build and push images, without deploying |
| `utils/deploy.sh <dev\|prod>` | Build, push and deploy. `--dry-run` shows the plan. prod takes only a clean checkout of exactly origin/master |
| `utils/logs.sh <dev\|prod> [api\|ui]` | Recent container logs, read-only |
| `utils/cleanup.sh` | Delete old image versions from the registry and the Docker host. `--dry-run` shows the plan |
| `utils/tunnel.sh prod` | SSH tunnel from `localhost:8888` to the production API |
| `utils/readme-screenshots.sh` | Regenerate the README images from invented comics |
| `utils/verify-json-files.sh <cache_root>` | Check a data folder's JSON files and strip metadata |
| `utils/test/run-tests.sh` | Test the deploy scripts in a sandbox. Review every baseline diff that `--update` writes |

Before building, deploying or changing a script, read [scripts.md](docs/development/scripts.md).

## Where to Read More

| When the task involves | Read |
|------------------------|------|
| Module structure, key classes, facades, caching | [architecture.md](docs/design/architecture.md) |
| GraphQL or REST: auth, roles, pagination, errors | [api/overview.md](docs/api/overview.md), then the page for the area in `docs/api/` |
| Downloading and saving strips | [download-pipeline.md](docs/design/download-pipeline.md) |
| Image checks, duplicates, color detection | [image-validation.md](docs/design/image-validation.md) |
| Adding or fixing a comic source | [downloader-strategies.md](docs/design/downloader-strategies.md), and [sources.md](docs/sources.md) for the supported sites |
| The Sources page, catalogs, start dates | [source-catalog.md](docs/design/source-catalog.md) |
| Comics Hub: tokens, cookies, prefetching, the reader's loading | [comic-hub-data.md](docs/design/comic-hub-data.md) |
| Comics Hub: page shell, theme, images, overlays, error pages | [comic-hub-ui.md](docs/design/comic-hub-ui.md) |
| Batch jobs and schedules | [batch-jobs.md](docs/design/batch-jobs.md), and [adding-batch-jobs.md](docs/design/adding-batch-jobs.md) for a new one |
| Files on disk: layout, atomic writes, safe reads | [storage/overview.md](docs/storage/overview.md), then the page for the file in `docs/storage/` |
| Setting up an instance, the first admin | [running.md](docs/running.md) |
| Anything else | [docs/README.md](docs/README.md), the full index |
