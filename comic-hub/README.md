# Comic Hub

Next.js web frontend for ComicCacher — browse, read, and manage comic strip subscriptions.

## Tech Stack

- **Framework:** Next.js 16 (App Router), React 19, TypeScript (strict)
- **Styling:** Tailwind CSS 4, Radix UI / shadcn components
- **Data Fetching:** TanStack Query v5, graphql-request v7, GraphQL Codegen
- **Forms:** react-hook-form + Zod
- **State:** Zustand v5 (display preferences, including the theme, applied by `ThemeSync` and an inline script in `<head>`); auth uses httpOnly cookies
- **Testing:** Vitest, React Testing Library, with `fetch` and generated hooks stubbed per test (tests run in `America/Toronto` so date bugs show up on UTC CI)

## Prerequisites

- Node 24 (see `.nvmrc`)
- Backend GraphQL endpoint (the dev API is `http://portainer.stapledon.ca:8087/graphql`)

## Getting Started

To run against the dev API, use the script from the repo root. It picks the Node version from `.nvmrc`, installs dependencies if needed, checks the API is up and starts `next dev` on http://localhost:3000:

```bash
./utils/dev-ui.sh                                        # dev API on portainer
./utils/dev-ui.sh --api http://localhost:8888/graphql    # another endpoint, e.g. prod via utils/tunnel.sh prod
```

To run by hand:

```bash
cp .env.example .env.local   # configure NEXT_PUBLIC_GRAPHQL_ENDPOINT
npm install
npm run dev                   # http://localhost:3000
```

For a test login on the dev instance, see "Dev Tokens" in [`docs/api/overview.md`](../docs/api/overview.md).

## Scripts

| Command | Description |
|---------|-------------|
| `npm run dev` | Start dev server |
| `npm run build` | Production build (standalone output) |
| `npm run codegen` | Generate TypeScript types + hooks from GraphQL schema |
| `npm run codegen:watch` | Codegen in watch mode |
| `npm test` | Run tests (Vitest) |
| `npm run test:ui` | Vitest with browser UI |
| `npm run test:coverage` | Coverage report |
| `npm run lint` | ESLint |

## Project Structure

```
src/
├── app/
│   ├── api/
│   │   ├── graphql/route.ts      # Server proxy: cookie → Bearer, token refresh
│   │   ├── login/route.ts        # Login → set httpOnly cookies
│   │   ├── register/route.ts     # Register → set httpOnly cookies
│   │   ├── logout/route.ts       # Revoke tokens, clear cookies
│   │   ├── forgot-password/      # Request a password reset email
│   │   ├── reset-password/       # Set a new password from the emailed token
│   │   └── health/route.ts       # Container health check
│   ├── (auth)/                   # Login, register, forgot/reset password
│   ├── (dashboard)/              # Dashboard, comics, preferences, sources; (operations)/ has batch jobs, metrics, retrieval status
│   └── (reader)/                 # Strip reader (comics/[id]/read) and Daily Reader (read)
├── components/
│   ├── ui/                       # shadcn components
│   ├── auth/                     # AuthHeader, ErrorBanner
│   ├── brand/                    # Comics Hub mark
│   ├── illustrations/            # Empty-state illustrations
│   ├── batch-jobs/               # JobCard, LogViewer, parameter controls
│   ├── comics/                   # ComicTile, FavoriteCard
│   ├── dashboard/                # Dashboard sections
│   ├── daily-reader/              # Daily Reader (every comic for one date), lightbox
│   ├── metrics/                  # Per-comic metrics table
│   ├── reader/                   # Single-comic reader (desktop scroll, mobile swipe)
│   ├── retrieval-status/         # Results grid, source health, comic detail panel
│   ├── sources/                  # Source cards and catalog
│   ├── layout/                   # Sidebar, Header, NavRail, MobileNav, Logo
│   └── theme/                    # ThemeSync, PreferencesSync, theme bootstrap script
├── contexts/
│   └── user-context.tsx          # Server-fetched user data
├── hooks/
│   ├── use-auth.ts               # useLogout (the auth pages call the API routes directly)
│   ├── use-fetch-all-pages.ts    # Follows an infinite query's cursor to the last page
│   ├── use-all-comics.ts         # Every comic, past the 50-per-page cap
│   ├── use-favorite.ts           # Add/remove a favorite with an optimistic update
│   ├── use-reader.ts             # Strip reader state (infinite stripWindow query)
│   ├── use-save-last-read.ts     # Saves the strip being read as the last read
│   ├── use-strip-scroller.ts     # Desktop reader's virtual list: scrolling and loading more
│   ├── use-strip-lightbox.ts     # Desktop reader's fullscreen view
│   ├── use-reader-keys.ts        # The desktop readers' keyboard shortcuts
│   ├── use-newest-first.ts       # Reader scroll order preference
│   ├── use-daily-reader.ts        # Daily Reader state
│   ├── use-reading-list.ts       # Reader's reading list
│   ├── use-random-strip.ts       # Random strip button
│   ├── use-missing-dates.ts      # Dates with no strip, for the date picker
│   ├── use-retry-strip.ts        # Retry a failed download (Retrieval Status)
│   ├── use-source-*.ts, use-catalog-*.ts   # Sources page
│   ├── use-lightbox.ts, use-pinch-zoom.ts, use-swipe.ts, use-fullscreen.ts
│   ├── use-landscape-fullscreen.ts # Full screen when a phone turns sideways
│   ├── use-hydrated.ts           # False until hydration, for client-only state
│   └── use-responsive-nav.ts     # Breakpoint detection
├── lib/
│   ├── auth/
│   │   ├── api-call.ts           # callApi() — every server-side call to the API
│   │   ├── auth-route.ts         # authRoute() — login, register, forgot/reset password handlers
│   │   ├── constants.ts          # Cookie names and the backend endpoint
│   │   ├── session.ts            # getCurrentUser() — server-side user fetch
│   │   ├── graphql-server.ts     # serverGraphql() — server-side requests with the user's token
│   │   └── tokens.ts             # Token refresh, setting and clearing the auth cookies
│   ├── graphql-client.ts         # Client fetcher for codegen (no auth logic)
│   ├── server-queries.ts         # Server lookups shared within a render (React cache)
│   ├── query-prefetch.ts         # Prefetch queries on the server
│   ├── server-log.ts             # Server-side API call logging
│   ├── comic-title.ts            # Page titles
│   ├── date-utils.ts             # Strip dates (YYYY-MM-DD) as local calendar days, display formats
│   ├── initials.ts               # Initials for comics and users without a picture
│   ├── navigation-history.ts     # In-app back navigation
│   ├── gravatar.ts               # Gravatar URL generation
│   ├── preferences-defaults.ts   # Default preference values
│   ├── providers.tsx             # QueryClientProvider
│   ├── roles.ts                  # Role utilities (USER, OPERATOR, ADMIN)
│   ├── safe-redirect.ts          # Rejects off-site ?from= redirects
│   ├── sort.ts                   # Name ordering shared by every comic list
│   ├── status-tones.ts           # Status badge colours
│   ├── theme.ts                  # Applies the theme to <html>
│   ├── utils.ts                  # General utilities
│   └── validations/auth.ts       # Zod schemas
├── stores/
│   └── preferences-store.ts      # User display preferences
├── graphql/operations/           # .graphql query/mutation files
├── generated/graphql.ts          # Codegen output (do not edit)
├── types/                        # User, batch job and source types
├── test/                         # Test setup, mocks and fixtures
├── instrumentation.ts            # Logs server errors
└── proxy.ts                      # Refreshes an expired access token and sets the CSP before a page renders
```

## Auth Architecture

Tokens are stored in **httpOnly cookies** (never accessible to JavaScript):

1. `/api/login`, `/api/register` and `/api/reset-password` call the backend and set httpOnly cookies (route handlers send the generated operation documents, so every query lives in `src/graphql/operations`)
2. Client components fetch data via generated hooks → fetcher POSTs to `/api/graphql`
3. The server proxy reads the cookie, attaches the Bearer header, and forwards to the backend
4. The proxy refreshes a missing, expired or rejected access token server-side before returning a 401. When the API is down it returns a 502 and keeps the cookies
5. Server layouts check the session with `getCurrentUser()`. Before a page renders, `src/proxy.ts` refreshes an expired access token, since server components can't set cookies. It never redirects: the layouts are the auth gate

## Docker

Build and push the image with `utils/build.sh <dev|prod> --ui <version>` from the repo root, or build and deploy it with `utils/deploy.sh prod --ui <version>`. Podman builds need `BUILDAH_FORMAT=docker` to keep the `HEALTHCHECK`; `build.sh` sets it.

`build.sh` also passes the build arguments `VERSION`, `GIT_COMMIT` and `GIT_BRANCH`, which the About dialog shows with the build time. Without them, as with `npm run dev`, it says "Local build".

Exposes port 8080. Uses multi-stage Node 24 Alpine build with standalone output.
