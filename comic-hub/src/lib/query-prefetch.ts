import 'server-only';
import { cookies, headers } from 'next/headers';
import { dehydrate, noop, QueryClient, type DehydratedState } from '@tanstack/react-query';
import { JWT_COOKIE } from '@/lib/auth/constants';

/**
 * Runs the prefetches in a QueryClient of their own and returns what succeeded, for a `HydrationBoundary`.
 * A failed one is left out, so the browser fetches it as it would without the prefetch. Without a token none
 * run: pages render alongside the layout that redirects to /login.
 */
export async function prefetchState(
  ...prefetches: Array<(queryClient: QueryClient) => Promise<unknown>>
): Promise<DehydratedState> {
  // Never shared: it would serve one user's data to the next
  const queryClient = new QueryClient();
  if ((await cookies()).get(JWT_COOKIE)) {
    await Promise.all(prefetches.map((prefetch) => prefetch(queryClient).catch(noop)));
  }
  return dehydrate(queryClient);
}

/**
 * Whether the render answers a page load, not an in-app navigation or a `Link` prefetch, whose `fetch` sends
 * `Sec-Fetch-Dest: empty` (Next hides its own RSC headers from `headers()`). A missing header counts as a load.
 */
export async function isDocumentLoad(): Promise<boolean> {
  return (await headers()).get('sec-fetch-dest') !== 'empty';
}
