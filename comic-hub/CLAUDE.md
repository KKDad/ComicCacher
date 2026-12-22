# Comic Hub Coding Standards

Next.js 16 / React 19 frontend. Server-rendered by default with TanStack Query for client cache. All backend access goes through `/api/*` route handlers — never directly from the browser.

## Stack

- Next.js 16.x (App Router, Turbopack dev server)
- React 19.x
- TypeScript 6 (7 waits for typescript-eslint support)
- Tailwind CSS 4 (zero-config, `@import "tailwindcss"` in `globals.css`)
- TanStack Query v5 for client fetches; `serverGraphql` (`src/lib/auth/graphql-server.ts`) for server-side GraphQL fetches
- Radix UI primitives + shadcn/ui generated components
- React Hook Form + Zod for forms
- Vitest + React Testing Library for tests

## App Router Rules

- **Server components by default.** Add `'use client'` only when you need state, effects, refs, browser APIs, or event handlers.
- Auth and session checks belong in **server layouts**, never in client components. The canonical example is `src/app/(dashboard)/layout.tsx`, which calls `getCurrentUser()` server-side and redirects unauthenticated users.
- Route groups: `(auth)` for login/registration, `(dashboard)` for the authenticated app, `(reader)` for the comic-reader experience. Inside `(dashboard)`, `(operations)` holds the operator pages (metrics, retrieval status, batch jobs): its server layout 404s anyone without OPERATOR or ADMIN, as `sources/layout.tsx` does for `/sources`. Put a new operator page there.
- `src/proxy.ts` refreshes an expired access token before a page renders (server components can't set cookies), forwarding the new cookies to the render and the browser. It never redirects: auth gates live in server layouts, and route handlers own the auth boundary and their own refresh for `/api/*`, which the proxy skips.
- `src/proxy.ts` also sends each page its Content-Security-Policy (`src/lib/csp.ts`) with a fresh nonce, so every page renders on request. An inline `<script>` needs the nonce (read it from the `x-nonce` header, as the root layout does), and a new external host for images, scripts or requests must be added to the policy. Check the browser console for violations: tests don't show them. Code that probes for `eval` trips the policy too (hence `z.config({ jitless: true })`).

## Data Fetching & Auth

- Every operation lives in `src/graphql/operations/*.graphql`; route handlers send the generated document (`LoginDocument.toString()`), never an inline query string.
- Every server-side call to the API goes through `callApi()` (`src/lib/auth/api-call.ts`), which logs the timing line, sends the request id and never throws: an unreachable API or an answer that isn't JSON comes back as an answer without `json`. `isApiFailure()` tells "the API is broken" from "the API said no".
- All GraphQL traffic goes through `src/app/api/graphql/route.ts`. The route handler injects the JWT from httpOnly cookies and forwards to the backend, using the shared helpers in `src/lib/auth/tokens.ts`. It refreshes first when the access token is missing or expired (the backend would treat the request as anonymous and answer `FORBIDDEN`, not `UNAUTHENTICATED`), and refreshes and retries once on 401 / `UNAUTHENTICATED`. Clone this pattern for any new authenticated route handler.
- The forms that work without a session (login, register, forgot and reset password) are `authRoute()` handlers (`src/lib/auth/auth-route.ts`): a 400 for bad input, a 502 with a message the form shows when the API is down, otherwise what the route's `respond` returns.
- **Only a rejected refresh token clears the cookies.** `refreshTokens()` returns `'rejected'` or `'unavailable'`; on `'unavailable'` keep them, or an API restart signs everyone out. Requests that arrive together each refresh the same token, which is safe because the backend doesn't revoke the old one.
- Auth cookies: `httpOnly: true`, `secure: process.env.NODE_ENV === 'production'`, `sameSite: 'lax'`. Never expose tokens to client JavaScript. Write them only with `setAuthCookies()` and `clearAuthCookies()`. `setAuthCookies()` also writes the remember cookie, which tells the next refresh whether to keep a persistent session or one that ends with the browser. Login takes that from "Keep me signed in"; register and reset password have no such box and use its default, on.
- Session validation in server layouts uses `cache: 'no-store'` to ensure fresh JWT verification on every render.
- Server lookups shared by layouts, pages and `generateMetadata` go through React `cache()`d functions (`getCurrentUser`, `src/lib/server-queries.ts`), so one render makes one request. `cache()` only works within a server render, not in route handlers.
- **Prefetch and hydrate:** to put data in the first HTML, a server component runs `prefetchState()` (`src/lib/query-prefetch.ts`: a new QueryClient per call, nothing without a token, failures left out so the browser fetches them) and wraps the client component in `<HydrationBoundary>`. Take the key from the hook's `getKey()`. Options the server and a `'use client'` hook both need live outside the client file (`src/lib/all-comics-query.ts`): a server component only gets a client reference to a value exported from one. A page whose data is usually cached already (Home) prefetches only when `isDocumentLoad()`, so in-app navigation to it doesn't wait on the API.
- **The reader streams instead of awaiting** (`streamState()`): `comics/[id]/read` waits for the saved position but not for the strips, which it dehydrates while pending. Home awaits because its content is in its server HTML. The reader's is not (a skeleton until the viewport is known), and a page that finishes after the `loading.tsx` skeleton has painted is revealed no earlier than 300 ms after that paint, which would hold the strips back. It does so on every navigation, with the keys and options in `src/lib/reader-window.ts`, which `useReader` shares. With no saved position only the newest-strip lookup can be streamed: the window's key depends on its answer.
  - `OpeningStripPreload` awaits the opening strip in its own `<Suspense>`, so the preload goes out as soon as the strip is known.
  - A streamed query that fails reaches the browser as a failed first attempt, which it retries. For an infinite query TanStack Query 5 retries the same rejected promise, so `Providers` sets a default `queryFn` for strip windows (`setStripWindowDefaults`). Streaming another infinite query needs the same.
  - The client component takes `?date=` from `useSearchParams()`, not from a page prop: the reader rewrites the URL with `history.replaceState`, and Back can restore the page with its first props, which would reopen the old strip.
  - It hydrates through `StripHydration`, not a bare `HydrationBoundary`, which would cut a paged-through strip window back to one page and move the view.
- Preferences are hydrated by the `(dashboard)` and `(reader)` layouts (`prefetchPreferences`), not by pages: `PreferencesSync` reads them outside any page's boundary.
- **Server Actions are intentionally NOT adopted.** Mutations route through `/api/*` handlers because token refresh logic lives there. `proxy.ts` refreshes only for page renders, so this still holds.
- **Logout flow:** `/api/logout` calls the GraphQL `logout` mutation before clearing cookies. It refreshes an expired access token first, as the API needs a valid one to know whose tokens to revoke. The backend sets the user's `tokensInvalidatedBefore` timestamp; the JWT filter and refresh path reject any token issued before the cutoff. The mutation is best-effort — if it fails, cookies are still cleared client-side.

## Layout, Theme & Titles

- **Responsive layout is CSS.** `DashboardShell` renders the sidebar, nav rail and mobile nav together and Tailwind breakpoints (`md`, `lg`) pick one, so the server HTML is already right. Use `useResponsiveNav` only when a component must render a different tree per device (the readers); it returns `null` on the server and during hydration, so render a skeleton for `null` rather than guess.
- **Viewport height:** use `dvh` (`h-dvh`, `min-h-dvh`), not `h-screen`, so mobile browser bars don't cut pages off. `viewportFit: "cover"` in the root layout makes `env(safe-area-inset-*)` work.
- **Full screen:** the mobile reader goes full screen with `useLandscapeFullscreen` (Fullscreen API): from its top-bar button, and on its own when a phone turns sideways (`usePhoneLandscape`, which also keeps a sideways phone on the mobile reader although it is wider than `md`). iPhone Safari has no Fullscreen API, so there the reader shows a one-time hint to add Comics Hub to the home screen, which runs `standalone` without Safari's bars.
- **Theme:** the inline script in the root layout sets the `<html>` class before paint and `ThemeSync` owns it after hydration (`src/lib/theme.ts`). Read the theme from the preferences store; don't set it on `document.documentElement` anywhere else.
- **Colour tokens:** text tokens must hold 4.5:1 on `canvas` and `surface` in both themes (WCAG AA); check new pairs with a contrast calculation. A `--color-*` token defined only in `:root` generates no Tailwind class: add it to the `@theme inline` block too.
- **Page titles** use the metadata API with the root template `%s · Comics Hub`. Client pages get theirs from a sibling `layout.tsx` exporting `metadata`; comic pages use `generateMetadata` with `comicTitle()`.
- **Strip dates** are `YYYY-MM-DD` calendar days: parse and format them with `src/lib/date-utils.ts`, never `new Date(date)`, which reads them as UTC midnight and shows the previous day west of Greenwich. Tests run in `America/Toronto` to catch this.

## Error Boundaries & Loading States

The App Router requires explicit error and not-found handlers. The repo standard:
- `src/app/error.tsx` — root client error boundary (catches errors in any non-(global) route)
- `src/app/global-error.tsx` — last-resort boundary that owns its own `<html>`/`<body>`
- `src/app/not-found.tsx` — friendly 404
- `loading.tsx` per route segment that does server-side data fetching (already present for `(dashboard)` and `(reader)/comics/[id]/read`)

`src/instrumentation.ts` (`onRequestError`) logs one line per server render or route handler error, with the digest and request id, and never the query string (it can carry a reset token).
`ErrorReference` (`components/error-reference.tsx`) shows that digest on the error pages; `global-error.tsx` replaces the root layout, so it writes the line with inline styles.

When you add a new route segment that fetches on the server, add a sibling `loading.tsx` for the streaming skeleton.

## Images

- **`next/image` for every image.** No `<img>` and no `no-img-element` disables; lint fails on either.
- Comic images are `/api/v1/comics/**` paths, allowed by `images.localPatterns` in `next.config.ts`. The optimizer fetches them through the `/api/v1` rewrite without the user's cookies, which works because the backend serves them to anyone.
- Give every image `sizes`. In a box that sets the aspect ratio, use `fill` (the strips: `STRIP_SIZES` in `components/reader/strip-sizes.ts`); otherwise pass the strip's `width` / `height`, falling back to 900×300.
- For the LCP strip, set `loading="eager"` and `fetchPriority="high"`, not the `preload` prop of `next/image`: the reader has several candidate LCP images, where the Next 16 docs recommend against it.
- The one strip the reader opens on is preloaded with `react-dom`'s `preload()` (`PreloadStrip`), as the viewport-dependent readers aren't in the server HTML. Keep the call in a client component: from a server component it reaches the HTML only as a hint that JavaScript applies. Its `sizes` (`OPENING_STRIP_SIZES`) must resolve to the same width as the readers' images, or the strip is downloaded twice.
- `ImageWithFallback` shows its fallback text when there is no image or it fails to load.

## Z-Index Rules

All z-index values MUST use the project's semantic tokens defined in `globals.css` (`@theme inline` block). Never use Tailwind's numeric defaults (`z-10`, `z-20`, `z-50`, etc.) for layout or overlay stacking.

| Token | Value | Use For |
|-------|-------|---------|
| `z-base` | 0 | Main content area (`<main>`) |
| `z-dropdown` | 100 | Non-portaled dropdowns within content flow |
| `z-sticky` | 200 | Sticky/fixed chrome: header, sidebar, nav rail |
| `z-fixed` | 300 | Fixed UI: mobile bottom nav |
| `z-modal-backdrop` | 400 | Modal/sheet overlays (darkened background) |
| `z-modal` | 500 | Modal/sheet content panels |
| `z-popover` | 600 | Radix-portaled floating elements: dropdown menus, selects, popovers |
| `z-tooltip` | 700 | Tooltips |
| `z-toast` | 800 | Toast notifications |

**Why portaled dropdowns use `z-popover` (600), not `z-dropdown` (100):**
Radix UI portals render at `document.body`. They must float above the header/sidebar (200) and work correctly when triggered from inside modals (500). `z-popover` (600) satisfies both constraints.

**Naming nuance:** the scale is defined once, as `--z-index-*` in the `@theme inline` block, which is what generates the `z-popover` etc. utilities. There are no separate `--z-*` custom properties.

**When adding new shadcn/ui components:** The generated code uses Tailwind's `z-50` by default. Always replace `z-50` with the correct semantic token from the table above.

**Numeric z-index (`z-10`, `z-20`):** Acceptable only for local stacking within a component (e.g., badge over avatar). Never for global/cross-component layering.

## Testing

- Vitest + React Testing Library. Run with `npm test` or `npm run test:coverage`.
- Coverage thresholds enforced: 90% statements/lines/functions, 87% branches.
- Excluded from coverage: `src/components/ui/**` (generated shadcn), `src/generated/**` (GraphQL codegen), `src/types/**`.
- Mock backend calls by stubbing `fetch` (route handlers) or `vi.mock('@/generated/graphql')` (components).
- No `as any` in tests (lint fails on it). Mock generated hooks with `mockQueryResult` / `mockInfiniteQueryResult` / `mockMutationResult`, and fire a component's mutation callbacks with `captureMutation`, all from `src/test/mock-query.ts`. For cookies, the router, search params and fixtures use `mockCookieStore` (`src/test/mock-cookies.ts`), `mockRouter` / `mockSearchParams` (`src/test/mock-next.ts`) and `mockComic` (`src/test/test-utils.tsx`).
- `next/image` points `src` at the optimizer: read the original URL with `imageSrc(img)` from `src/test/test-utils.tsx`.

## GraphQL Codegen

- Schema lives in the backend. Run `npm run codegen` after backend schema changes; the watch mode is `npm run codegen:watch`.
- Generated TypeScript lands in `src/generated/` — never edit by hand, never commit changes that bypass codegen. CI fails if `src/generated` differs from a fresh `npm run codegen`.
- Only `typescript-operations` runs, not the `typescript` plugin, so there are no schema object types: derive them from operation results (see `src/types/batch-jobs.ts`). Enums are `const` objects with a matching union type, and the `Date` / `DateTime` scalars are `string`.

<!-- BEGIN:nextjs-agent-rules -->

# This is NOT the Next.js you know

This version has breaking changes — APIs, conventions, and file structure may all differ from your training data. Read the relevant guide in `node_modules/next/dist/docs/` (resolved from this file's directory; in monorepos the `next` package may not be visible from the repo root) before writing any code. Heed deprecation notices.

This block is written and re-added by `next dev` — verify at `node_modules/next/dist/server/lib/generate-agent-files.js`. Removing it from a diff only re-creates the uncommitted change; committing it with your work keeps the tree clean.

<!-- END:nextjs-agent-rules -->
