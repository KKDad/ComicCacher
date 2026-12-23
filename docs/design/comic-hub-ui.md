# Comics Hub: Layout, Images and Errors

How Comics Hub lays out pages, shows images and handles errors. The rules in short are in [comic-hub/CLAUDE.md](../../comic-hub/CLAUDE.md). Paths are relative to `comic-hub/`.

## Layout, Theme & Titles

- **Responsive layout is CSS.** `DashboardShell` renders the sidebar, nav rail and mobile nav together and Tailwind breakpoints (`md`, `lg`) pick one, so the server HTML is already right. Use `useResponsiveNav` only when a component must render a different tree per device (the readers); it returns `null` on the server and during hydration, so render a skeleton for `null` rather than guess.
- **Viewport height:** use `dvh` (`h-dvh`, `min-h-dvh`), not `h-screen`, so mobile browser bars don't cut pages off. `viewportFit: "cover"` in the root layout makes `env(safe-area-inset-*)` work.
- **Full screen:** the mobile reader goes full screen with `useLandscapeFullscreen` (Fullscreen API): from its top-bar button, and on its own when a phone turns sideways (`usePhoneLandscape`, which also keeps a sideways phone on the mobile reader although it is wider than `md`). iPhone Safari has no Fullscreen API, so there the reader shows a one-time hint to add Comics Hub to the home screen, which runs `standalone` without Safari's bars.
- **Theme:** the inline script in the root layout sets the `<html>` class before paint and `ThemeSync` owns it after hydration (`src/lib/theme.ts`). Read the theme from the preferences store; don't set it on `document.documentElement` anywhere else.
- **Colour tokens:** text tokens must hold 4.5:1 on `canvas` and `surface` in both themes (WCAG AA); check new pairs with a contrast calculation. A `--color-*` token defined only in `:root` generates no Tailwind class: add it to the `@theme inline` block too.
- **Page titles** use the metadata API with the root template `%s · Comics Hub`. Client pages get theirs from a sibling `layout.tsx` exporting `metadata`; comic pages use `generateMetadata` with `comicTitle()`.
- **Strip dates** are `YYYY-MM-DD` calendar days: parse and format them with `src/lib/date-utils.ts`, never `new Date(date)`, which reads them as UTC midnight and shows the previous day west of Greenwich. Tests run in `America/Toronto` to catch this.

## Images

- **`next/image` for every image.** No `<img>` and no `no-img-element` disables; lint fails on either.
- Comic images are `/api/v1/comics/**` paths, allowed by `images.localPatterns` in `next.config.ts`. The optimizer fetches them through the `/api/v1` rewrite without the user's cookies, which works because the backend serves them to anyone.
- Give every image `sizes`. In a box that sets the aspect ratio, use `fill` (the strips: `STRIP_SIZES` in `components/reader/strip-sizes.ts`); otherwise pass the strip's `width` / `height`, falling back to 900×300.
- For the LCP strip, set `loading="eager"` and `fetchPriority="high"`, not the `preload` prop of `next/image`: the reader has several candidate LCP images, where the Next 16 docs recommend against it.
- The one strip the reader opens on is preloaded with `react-dom`'s `preload()` (`PreloadStrip`), as the viewport-dependent readers aren't in the server HTML. Keep the call in a client component: from a server component it reaches the HTML only as a hint that JavaScript applies. Its `sizes` (`OPENING_STRIP_SIZES`) must resolve to the same width as the readers' images, or the strip is downloaded twice.
- A strip of several images is stacked under its first one (`ExtraStripImages`), loading as they near the screen. In the mobile reader and the lightbox, which fit a single image to the screen, a stack scrolls instead. The desktop reader opens a strip taller than the view at its top, and any other strip centred.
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

## Error Boundaries & Loading States

The App Router requires explicit error and not-found handlers. The repo standard:
- `src/app/error.tsx` — root client error boundary (catches errors in any non-(global) route)
- `src/app/global-error.tsx` — last-resort boundary that owns its own `<html>`/`<body>`
- `src/app/not-found.tsx` — friendly 404
- `loading.tsx` per route segment that does server-side data fetching (already present for `(dashboard)` and `(reader)/comics/[id]/read`)

`src/instrumentation.ts` (`onRequestError`) logs one line per server render or route handler error, with the digest and request id, and never the query string (it can carry a reset token).
`ErrorReference` (`components/error-reference.tsx`) shows that digest on the error pages; `global-error.tsx` replaces the root layout, so it writes the line with inline styles.

When you add a new route segment that fetches on the server, add a sibling `loading.tsx` for the streaming skeleton.
