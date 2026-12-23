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
- `src/proxy.ts` runs before each page renders: it refreshes an expired access token and sets the Content-Security-Policy. It never redirects.
- An inline `<script>` needs the nonce from the `x-nonce` header, and a new external host for images, scripts or requests must be added to `src/lib/csp.ts`. Check the browser console for violations: tests don't show them.
- A new route segment that fetches on the server needs a sibling `loading.tsx`.

## Data Fetching & Auth

- Every operation lives in `src/graphql/operations/*.graphql`; route handlers send the generated document, never an inline query string.
- Server-side calls to the API go through `callApi()` (`src/lib/auth/api-call.ts`). Browser GraphQL goes through `src/app/api/graphql/route.ts`: clone its pattern for any new authenticated route handler. Forms that work without a session are `authRoute()` handlers.
- **Only a rejected refresh token clears the cookies.** When the API is unavailable, keep them, or an API restart signs everyone out.
- Never expose tokens to client JavaScript. Write the auth cookies only with `setAuthCookies()` and `clearAuthCookies()`.
- Server lookups shared by layouts, pages and `generateMetadata` go through React `cache()`d functions (`getCurrentUser`, `src/lib/server-queries.ts`).
- To put data in the first HTML, use `prefetchState()` with `<HydrationBoundary>`. The reader streams instead, with `streamState()` and `StripHydration`.
- **Server Actions are intentionally NOT adopted.** Mutations route through `/api/*` handlers, where the token refresh logic lives.

Before changing tokens, cookies, sessions, logout, the proxy, prefetching or how the reader loads, read [comic-hub-data.md](../docs/design/comic-hub-data.md).

## Layout, Images & Errors

- **Responsive layout is CSS**, through Tailwind breakpoints. Use `useResponsiveNav` only when a component must render a different tree per device; it returns `null` on the server, so render a skeleton for `null`.
- Use `dvh` (`h-dvh`, `min-h-dvh`), not `h-screen`.
- Read the theme from the preferences store; only `ThemeSync` sets it on `document.documentElement`.
- Text colour tokens must hold 4.5:1 on `canvas` and `surface` in both themes. A new `--color-*` token goes in the `@theme inline` block too, or it generates no Tailwind class.
- Page titles use the metadata API with the root template `%s · Comics Hub`.
- Strip dates are `YYYY-MM-DD` calendar days: parse and format them with `src/lib/date-utils.ts`, never `new Date(date)`, which shows the previous day west of Greenwich.
- **`next/image` for every image**, always with `sizes`. No `<img>`; lint fails on it.
- **Z-index uses the tokens** in `globals.css`: `z-base`, `z-dropdown`, `z-sticky`, `z-fixed`, `z-modal-backdrop`, `z-modal`, `z-popover`, `z-tooltip`, `z-toast`. Portaled dropdowns, selects and popovers use `z-popover`. Replace the `z-50` that generated shadcn/ui components come with. Numeric values are only for stacking inside one component.

Before changing the page shell, full screen, theme, strip images and their preloading, overlays or error pages, read [comic-hub-ui.md](../docs/design/comic-hub-ui.md).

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
