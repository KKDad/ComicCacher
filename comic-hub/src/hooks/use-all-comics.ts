'use client';

import { useMemo } from 'react';
import { useInfiniteGetComicsQuery } from '@/generated/graphql';
import { ALL_COMICS_OPTIONS, ALL_COMICS_VARIABLES } from '@/lib/all-comics-query';
import { useFetchAllPages } from './use-fetch-all-pages';

/**
 * Loads every comic by following the connection's cursor until the last page.
 * Use it wherever a view must cover the whole catalogue (favorites, reading
 * list, latest updates); a single `first: N` page silently drops the rest.
 */
export function useAllComics() {
  const query = useInfiniteGetComicsQuery(ALL_COMICS_VARIABLES, ALL_COMICS_OPTIONS);
  const { data, error } = query;
  // Partial lists would make favorites flicker in one page at a time.
  const isLoading = useFetchAllPages(query);

  const comics = useMemo(
    () => data?.pages.flatMap((page) => page.comics.edges.map((edge) => edge.node)) ?? [],
    [data],
  );

  return { comics, error, isLoading };
}
