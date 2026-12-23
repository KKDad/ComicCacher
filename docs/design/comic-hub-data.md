# Comics Hub: Data Fetching and Auth

How Comics Hub calls the API, keeps users signed in, and gets data into the first page. The rules in short are in [comic-hub/CLAUDE.md](../../comic-hub/CLAUDE.md). Paths are relative to `comic-hub/`.

## Calling the API

- Every operation lives in `src/graphql/operations/*.graphql`; route handlers send the generated document (`LoginDocument.toString()`), never an inline query string.
- Every server-side call to the API goes through `callApi()` (`src/lib/auth/api-call.ts`), which logs the timing line, sends the request id and never throws: an unreachable API or an answer that isn't JSON comes back as an answer without `json`. `isApiFailure()` tells "the API is broken" from "the API said no".
- All GraphQL traffic goes through `src/app/api/graphql/route.ts`. The route handler injects the JWT from httpOnly cookies and forwards to the backend, using the shared helpers in `src/lib/auth/tokens.ts`. It refreshes first when the access token is missing or expired (the backend would treat the request as anonymous and answer `FORBIDDEN`, not `UNAUTHENTICATED`), and refreshes and retries once on 401 / `UNAUTHENTICATED`. Clone this pattern for any new authenticated route handler.
- The forms that work without a session (login, register, forgot and reset password) are `authRoute()` handlers (`src/lib/auth/auth-route.ts`): a 400 for bad input, a 502 with a message the form shows when the API is down, otherwise what the route's `respond` returns.
- **Server Actions are intentionally NOT adopted.** Mutations route through `/api/*` handlers because token refresh logic lives there. `proxy.ts` refreshes only for page renders, so this still holds.

## Tokens, Cookies and Sessions

- **Only a rejected refresh token clears the cookies.** `refreshTokens()` returns `'rejected'` or `'unavailable'`; on `'unavailable'` keep them, or an API restart signs everyone out. Requests that arrive together each refresh the same token, which is safe because the backend doesn't revoke the old one.
- Auth cookies: `httpOnly: true`, `secure: process.env.NODE_ENV === 'production'`, `sameSite: 'lax'`. Never expose tokens to client JavaScript. Write them only with `setAuthCookies()` and `clearAuthCookies()`. `setAuthCookies()` also writes the remember cookie, which tells the next refresh whether to keep a persistent session or one that ends with the browser. Login takes that from "Keep me signed in"; register and reset password have no such box and use its default, on.
- Session validation in server layouts uses `cache: 'no-store'` to ensure fresh JWT verification on every render.
- **Logout flow:** `/api/logout` calls the GraphQL `logout` mutation before clearing cookies. It refreshes an expired access token first, as the API needs a valid one to know whose tokens to revoke. The backend sets the user's `tokensInvalidatedBefore` timestamp; the JWT filter and refresh path reject any token issued before the cutoff. The mutation is best-effort — if it fails, cookies are still cleared client-side.

## The Proxy and the Content-Security-Policy

- `src/proxy.ts` refreshes an expired access token before a page renders (server components can't set cookies), forwarding the new cookies to the render and the browser. It never redirects: auth gates live in server layouts, and route handlers own the auth boundary and their own refresh for `/api/*`, which the proxy skips.
- `src/proxy.ts` also sends each page its Content-Security-Policy (`src/lib/csp.ts`) with a fresh nonce, so every page renders on request. An inline `<script>` needs the nonce (read it from the `x-nonce` header, as the root layout does), and a new external host for images, scripts or requests must be added to the policy. Check the browser console for violations: tests don't show them. Code that probes for `eval` trips the policy too (hence `z.config({ jitless: true })`).

## Prefetching and Streaming

- Server lookups shared by layouts, pages and `generateMetadata` go through React `cache()`d functions (`getCurrentUser`, `src/lib/server-queries.ts`), so one render makes one request. `cache()` only works within a server render, not in route handlers.
- **Prefetch and hydrate:** to put data in the first HTML, a server component runs `prefetchState()` (`src/lib/query-prefetch.ts`: a new QueryClient per call, nothing without a token, failures left out so the browser fetches them) and wraps the client component in `<HydrationBoundary>`. Take the key from the hook's `getKey()`. Options the server and a `'use client'` hook both need live outside the client file (`src/lib/all-comics-query.ts`): a server component only gets a client reference to a value exported from one. A page whose data is usually cached already (Home) prefetches only when `isDocumentLoad()`, so in-app navigation to it doesn't wait on the API.
- **The reader streams instead of awaiting** (`streamState()`): `comics/[id]/read` waits for the saved position but not for the strips, which it dehydrates while pending. Home awaits because its content is in its server HTML. The reader's is not (a skeleton until the viewport is known), and a page that finishes after the `loading.tsx` skeleton has painted is revealed no earlier than 300 ms after that paint, which would hold the strips back. It does so on every navigation, with the keys and options in `src/lib/reader-window.ts`, which `useReader` shares. With no saved position only the newest-strip lookup can be streamed: the window's key depends on its answer.
  - `OpeningStripPreload` awaits the opening strip in its own `<Suspense>`, so the preload goes out as soon as the strip is known.
  - A streamed query that fails reaches the browser as a failed first attempt, which it retries. For an infinite query TanStack Query 5 retries the same rejected promise, so `Providers` sets a default `queryFn` for strip windows (`setStripWindowDefaults`). Streaming another infinite query needs the same.
  - The client component takes `?date=` from `useSearchParams()`, not from a page prop: the reader rewrites the URL with `history.replaceState`, and Back can restore the page with its first props, which would reopen the old strip.
  - It hydrates through `StripHydration`, not a bare `HydrationBoundary`, which would cut a paged-through strip window back to one page and move the view.
- Preferences are hydrated by the `(dashboard)` and `(reader)` layouts (`prefetchPreferences`), not by pages: `PreferencesSync` reads them outside any page's boundary.
