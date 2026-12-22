import 'server-only';
import { cookies, headers } from 'next/headers';
import { defaultShouldDehydrateQuery, dehydrate, noop, QueryClient, type DehydratedState } from '@tanstack/react-query';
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
 * prefetchState for data the page shouldn't wait for. `start` starts the queries and resolves with their
 * promises without awaiting them; they are dehydrated pending, so each result reaches the browser's cache in
 * the page's own stream. The guarantees are prefetchState's: a client of its own, nothing without a token,
 * and no failure throws.
 */
export async function streamState(
  start: (queryClient: QueryClient) => Promise<Array<Promise<unknown>>>,
): Promise<DehydratedState> {
  const queryClient = new QueryClient();
  if ((await cookies()).get(JWT_COOKIE)) {
    await start(queryClient).then((queries) => queries.forEach((query) => query.catch(noop)), noop);
  }
  return dehydrate(queryClient, {
    shouldDehydrateQuery: (query) => defaultShouldDehydrateQuery(query) || query.state.status === 'pending',
    // Next keeps server error messages from the browser itself; redacting here would hide the cause in its log
    shouldRedactErrors: () => false,
  });
}

/**
 * Whether the render answers a page load, not an in-app navigation or a `Link` prefetch, whose `fetch` sends
 * `Sec-Fetch-Dest: empty` (Next hides its own RSC headers from `headers()`). A missing header counts as a load.
 */
export async function isDocumentLoad(): Promise<boolean> {
  return (await headers()).get('sec-fetch-dest') !== 'empty';
}
