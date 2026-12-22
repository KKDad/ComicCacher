// Which strips the reader asks for, shared by useReader and the server page so their query keys match.
// No 'use client' here: a server component would get a client reference instead of the value.
import type { QueryClient } from '@tanstack/react-query';
import {
  useGetStripWindowQuery,
  useInfiniteGetStripWindowQuery,
  type GetStripWindowQuery,
  type GetStripWindowQueryVariables,
  type GetUserPreferencesQuery,
} from '@/generated/graphql';

/** Strips either side of the date the reader opens on. */
const INITIAL_SPAN = 10;
/** Strips per older/newer page. The backend caps `stripWindow` before/after at 20. */
const PAGE_SIZE = 20;
/** Strips before the newest shown when the reader opens without a date. */
const LATEST_SPAN = 2;

const DAY_MS = 24 * 60 * 60 * 1000;

/** The lookup for the newest strip's date: a window ending far in the future. */
export function latestStripVariables(comicId: number): GetStripWindowQueryVariables {
  return { comicId, center: '9999-12-31', before: LATEST_SPAN, after: 0 };
}

export function stripWindowVariables(comicId: number, anchor: string): GetStripWindowQueryVariables {
  return { comicId, center: anchor, before: INITIAL_SPAN, after: INITIAL_SPAN };
}

export const STRIP_WINDOW_OPTIONS = {
  initialPageParam: {} as Partial<GetStripWindowQueryVariables>,
  getPreviousPageParam: (firstPage: GetStripWindowQuery): Partial<GetStripWindowQueryVariables> | undefined => {
    const comic = firstPage.comic;
    const first = comic?.stripWindow[0]?.date;
    if (!first || !comic?.oldest || first <= comic.oldest) return undefined;
    return { center: first, before: PAGE_SIZE, after: 0 };
  },
  getNextPageParam: (lastPage: GetStripWindowQuery): Partial<GetStripWindowQueryVariables> | undefined => {
    const comic = lastPage.comic;
    const last = comic?.stripWindow.at(-1)?.date;
    if (!last || !comic?.newest || last >= comic.newest) return undefined;
    return { center: last, before: 0, after: PAGE_SIZE };
  },
  staleTime: 5 * 60 * 1000,
};

/**
 * Gives the browser's client a queryFn for strip windows before anything hydrates. A window the server streamed
 * and then failed to fetch is retried with the options it was hydrated with, which have no queryFn until then:
 * every retry gets the same rejected promise, and the reader shows no strips without ever asking the API.
 */
export function setStripWindowDefaults(queryClient: QueryClient) {
  // The key's first part names the operation, whatever the variables
  const [operation] = useInfiniteGetStripWindowQuery.getKey(stripWindowVariables(0, ''));
  queryClient.setQueryDefaults([operation], {
    // The request useInfiniteGetStripWindowQuery makes
    queryFn: ({ queryKey, pageParam }) =>
      useGetStripWindowQuery.fetcher({
        ...(queryKey[1] as GetStripWindowQueryVariables),
        ...(pageParam as Partial<GetStripWindowQueryVariables>),
      })(),
  });
}

/**
 * The `?date=` to open on: a real `YYYY-MM-DD` day, at most tomorrow in UTC, which no time zone's today is past.
 * Anything else is ignored.
 */
export function urlStripDate(value: string | null | undefined): string | undefined {
  const time = Date.parse(value ?? '');
  // Only a real day in exactly this format survives the round trip
  if (!value || Number.isNaN(time) || new Date(time).toISOString().slice(0, 10) !== value) return undefined;
  return value <= new Date(Date.now() + DAY_MS).toISOString().slice(0, 10) ? value : undefined;
}

export function lastReadDate(data: GetUserPreferencesQuery | undefined, comicId: number): string | undefined {
  return data?.preferences?.lastReadDates.find((lr) => lr.comicId === comicId)?.date;
}
