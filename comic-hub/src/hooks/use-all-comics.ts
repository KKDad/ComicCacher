'use client';

import { useEffect, useMemo } from 'react';
import { useInfiniteGetComicsQuery } from '@/generated/graphql';
import { ALL_COMICS_OPTIONS, ALL_COMICS_VARIABLES } from '@/lib/all-comics-query';

/**
 * Loads every comic by following the connection's cursor until the last page.
 * Use it wherever a view must cover the whole catalogue (favorites, reading
 * list, latest updates); a single `first: N` page silently drops the rest.
 */
export function useAllComics() {
  const { data, error, isLoading, hasNextPage, isFetchingNextPage, fetchNextPage } =
    useInfiniteGetComicsQuery(ALL_COMICS_VARIABLES, ALL_COMICS_OPTIONS);

  useEffect(() => {
    if (hasNextPage && !isFetchingNextPage && !error) {
      fetchNextPage();
    }
  }, [hasNextPage, isFetchingNextPage, error, fetchNextPage]);

  const comics = useMemo(
    () => data?.pages.flatMap((page) => page.comics.edges.map((edge) => edge.node)) ?? [],
    [data],
  );

  return {
    comics,
    error,
    // Partial lists would make favorites flicker in one page at a time.
    isLoading: !error && (isLoading || !!hasNextPage),
  };
}
