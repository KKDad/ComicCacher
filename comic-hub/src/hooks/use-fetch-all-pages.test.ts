import { renderHook } from '@testing-library/react';
import { useFetchAllPages } from './use-fetch-all-pages';

const error = new Error('boom');

describe('useFetchAllPages', () => {
  it.each([
    ['fetches the next page when there is one', { hasNextPage: true }, { fetches: true, loading: true }],
    ['waits for a page on its way', { hasNextPage: true, isFetchingNextPage: true }, { fetches: false, loading: true }],
    ['stops, no longer loading, on an error', { hasNextPage: true, error }, { fetches: false, loading: false }],
    ['is loading until the first page arrives', { isLoading: true }, { fetches: false, loading: true }],
    ['is done after the last page', {}, { fetches: false, loading: false }],
  ])('%s', (_name, state, expected) => {
    const fetchNextPage = vi.fn();
    const { result } = renderHook(() =>
      useFetchAllPages({ error: null, isLoading: false, hasNextPage: false, isFetchingNextPage: false, fetchNextPage, ...state }),
    );

    expect(fetchNextPage).toHaveBeenCalledTimes(expected.fetches ? 1 : 0);
    expect(result.current).toBe(expected.loading);
  });
});
