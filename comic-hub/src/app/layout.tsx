import type { Metadata, Viewport } from "next";
import { headers } from "next/headers";
import { NONCE_HEADER } from "@/lib/csp";
import { Figtree, Bricolage_Grotesque, DynaPuff } from "next/font/google";
import "./globals.css";
import { Providers } from "@/lib/providers";
import { THEME_BOOTSTRAP_SCRIPT } from "@/lib/theme";
import { TITLE_TEMPLATE } from "@/lib/site-title";
import { InlineScript } from "@/components/theme/inline-script";

// Body text: rounder than a neutral grotesque, so it sits well beside DynaPuff
const figtree = Figtree({
  variable: "--font-primary",
  subsets: ["latin"],
  display: "swap",
});

// Section headings, comic names and strip dates
const bricolage = Bricolage_Grotesque({
  variable: "--font-heading",
  subsets: ["latin"],
  weight: ["600", "700"],
  display: "swap",
});

// The wordmark and page titles only
const dynaPuff = DynaPuff({
  variable: "--font-display",
  subsets: ["latin"],
  weight: ["700"],
  display: "swap",
});

// JetBrains Mono loads only on the batch-jobs pages that use it (see its layout).

export const metadata: Metadata = {
  title: { template: TITLE_TEMPLATE, default: "Comics Hub" },
  description: "Your personal comic strip collection",
  // A private collection: keep it out of search results. No robots.txt, since a crawler it blocks never sees this
  robots: { index: false, follow: false },
  // The home-screen app on iOS: no Safari bars, its own short name. The default status
  // bar keeps the page below it, so the headers need no top inset.
  appleWebApp: { capable: true, title: "Comics", statusBarStyle: "default" },
};

// Browser chrome matches the canvas (Newsprint / Ink). It follows the OS scheme, since a
// saved theme choice isn't known when the page is served. viewportFit lets
// env(safe-area-inset-*) pad the mobile nav and reader around notches.
export const viewport: Viewport = {
  themeColor: [
    { media: "(prefers-color-scheme: light)", color: "#F2ECDF" },
    { media: "(prefers-color-scheme: dark)", color: "#151417" },
  ],
  viewportFit: "cover",
};

export default async function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  // Reading it also renders every page on request, which a per-request nonce needs
  const nonce = (await headers()).get(NONCE_HEADER) ?? undefined;

  return (
    // suppressHydrationWarning: the inline script sets the theme class on <html> before React hydrates
    <html lang="en" suppressHydrationWarning>
      <head>
        <InlineScript html={THEME_BOOTSTRAP_SCRIPT} nonce={nonce} />
      </head>
      <body
        className={`${figtree.variable} ${bricolage.variable} ${dynaPuff.variable} antialiased`}
      >
        <Providers>{children}</Providers>
      </body>
    </html>
  );
}
