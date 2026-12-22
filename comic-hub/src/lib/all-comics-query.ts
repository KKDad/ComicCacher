// The query behind useAllComics, also prefetched on the server. No 'use client' here: a server component would
// get a client reference instead of the value.
import type { GetComicsQuery, GetComicsQueryVariables } from '@/generated/graphql';

/** The backend caps `comics(first:)` at 50. */
export const ALL_COMICS_VARIABLES: GetComicsQueryVariables = { first: 50 };

export const ALL_COMICS_OPTIONS = {
  initialPageParam: {} as GetComicsQueryVariables,
  getNextPageParam: (lastPage: GetComicsQuery): GetComicsQueryVariables | undefined =>
    lastPage.comics.pageInfo.hasNextPage ? { after: lastPage.comics.pageInfo.endCursor } : undefined,
  staleTime: 5 * 60 * 1000,
};
