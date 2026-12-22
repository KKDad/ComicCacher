'use client';

import { useMemo } from 'react';
import { HydrationBoundary, useQueryClient, type DehydratedState } from '@tanstack/react-query';

/**
 * HydrationBoundary for the streamed strips that leaves alone a window the browser has paged through.
 * Replacing it with the server's single page, on reopening a comic, drops strips around the one being
 * scrolled to and the desktop reader ends up on another.
 */
export function StripHydration({ state, children }: { state?: DehydratedState; children: React.ReactNode }) {
  const queryClient = useQueryClient();
  const hydrated = useMemo(
    () =>
      state && {
        ...state,
        queries: state.queries.filter(
          // Only an infinite query has pages
          ({ queryKey }) => !((queryClient.getQueryData<{ pages?: unknown[] }>(queryKey)?.pages?.length ?? 0) > 1),
        ),
      },
    [state, queryClient],
  );
  return <HydrationBoundary state={hydrated}>{children}</HydrationBoundary>;
}
