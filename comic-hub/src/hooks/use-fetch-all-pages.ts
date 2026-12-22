'use client';

import { useEffect } from 'react';
import type { UseInfiniteQueryResult } from '@tanstack/react-query';

/**
 * Follows an infinite query's cursor until the last page, one request at a time, and stops on an error. Returns whether the
 * full list is still loading, so callers can hold back a partial one, which would appear a page at a time.
 */
export function useFetchAllPages({
  error,
  isLoading,
  hasNextPage,
  isFetchingNextPage,
  fetchNextPage,
}: Pick<UseInfiniteQueryResult<unknown, unknown>, 'error' | 'isLoading' | 'hasNextPage' | 'isFetchingNextPage' | 'fetchNextPage'>): boolean {
  useEffect(() => {
    if (hasNextPage && !isFetchingNextPage && !error) {
      fetchNextPage();
    }
  }, [hasNextPage, isFetchingNextPage, error, fetchNextPage]);

  return !error && (isLoading || !!hasNextPage);
}
