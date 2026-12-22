import 'server-only';
import { cache } from 'react';
import type { DehydratedState } from '@tanstack/react-query';
import { serverGraphql } from '@/lib/auth/graphql-server';
import { prefetchState } from '@/lib/query-prefetch';
import {
  GetComicDocument,
  GetUserPreferencesDocument,
  useGetUserPreferencesQuery,
  type GetComicQuery,
  type GetUserPreferencesQuery,
} from '@/generated/graphql';

/** One lookup per render, shared by generateMetadata and the page. */
export const getComic = cache((id: number) => serverGraphql<GetComicQuery>(GetComicDocument.toString(), { id }));

/** One lookup per render, shared by the layout and the page. */
export const getUserPreferences = cache(() =>
  serverGraphql<GetUserPreferencesQuery>(GetUserPreferencesDocument.toString()),
);

/** The signed-in layouts' hydration state for `useGetUserPreferencesQuery`. */
export function prefetchPreferences(): Promise<DehydratedState> {
  return prefetchState((queryClient) =>
    // Called without TanStack's context argument: cache() keys on arguments, and the page calls it with none
    queryClient.query({ queryKey: useGetUserPreferencesQuery.getKey(), queryFn: () => getUserPreferences() }),
  );
}
