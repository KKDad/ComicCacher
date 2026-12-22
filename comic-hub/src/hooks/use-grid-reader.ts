'use client';

import { useCallback, useEffect, useMemo } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { useQueryClient } from '@tanstack/react-query';
import {
  useInfiniteGetComicsForDateQuery,
  useGetComicsForDateQuery,
  useGetUserPreferencesQuery,
  type GetComicsForDateQuery,
} from '@/generated/graphql';
import { usePreferencesStore } from '@/stores/preferences-store';
import { shiftIsoDate, todayIsoDate } from '@/lib/date-utils';
import { compareByName } from '@/lib/sort';
import { useRandomStrip } from './use-random-strip';
import type { LightboxItem } from '@/components/grid-reader/lightbox';

export interface GridComic {
  id: number;
  name: string;
  avatarUrl: string | null;
  oldest: string | null;
  newest: string | null;
  strip: {
    date: string;
    available: boolean;
    imageUrl: string | null;
    width: number | null;
    height: number | null;
    transcript: string | null;
    altText: string | null;
  } | null;
}

/** The backend caps `comics(first:)` at 50, so the Daily Reader pages through them. */
const PAGE_SIZE = 50;

/** Every page of a date's comics, however many that is. */
function comicsPaging(date: string) {
  return {
    queryKey: useInfiniteGetComicsForDateQuery.getKey({ first: PAGE_SIZE, date }),
    initialPageParam: {} as { after?: string | null },
    getNextPageParam: (lastPage: GetComicsForDateQuery) =>
      lastPage.comics.pageInfo.hasNextPage ? { after: lastPage.comics.pageInfo.endCursor } : undefined,
    staleTime: 5 * 60 * 1000,
  };
}

interface UseGridReaderOptions {
  initialDate?: string;
}

interface UseGridReaderReturn {
  date: string;
  comics: GridComic[];
  isLoading: boolean;
  /** The earliest strip date of the comics shown, or null until they load. */
  oldest: string | null;
  /** The newest date the reader goes to. */
  today: string;
  canGoPrevious: boolean;
  canGoNext: boolean;
  goToDate: (date: string) => void;
  goToNextDate: () => void;
  goToPreviousDate: () => void;
  goToToday: () => void;
  /** Goes to the earliest strip date of the comics shown; does nothing until they load. */
  goToOldest: () => void;
  /** Goes to a random strip date of one comic. */
  goToRandomOfComic: (comicId: number) => void;
  /** Goes to a random strip date of a random comic shown. */
  goToRandom: () => void;
  isLoadingRandom: boolean;
}

/** Whether a comic has an image to show for the date. */
export function hasStripImage(comic: GridComic): boolean {
  return Boolean(comic.strip?.available && comic.strip.imageUrl);
}

/** The comics' strips in the shape the lightbox shows. */
export function toLightboxItems(comics: GridComic[]): LightboxItem[] {
  return comics.map((c) => ({
    title: c.name,
    date: c.strip?.date ?? '',
    imageUrl: c.strip?.imageUrl ?? null,
    width: c.strip?.width ?? null,
    height: c.strip?.height ?? null,
    altText: c.strip?.altText ?? null,
  }));
}

export function useGridReader({ initialDate }: UseGridReaderOptions = {}): UseGridReaderReturn {
  const router = useRouter();
  const searchParams = useSearchParams();
  const queryClient = useQueryClient();
  const navMode = usePreferencesStore((s) => s.settings.readerNavMode);

  const today = todayIsoDate();
  const requested = searchParams.get('date') ?? initialDate ?? today;
  // A future date in the URL shows today
  const date = requested > today ? today : requested;

  const {
    data: comicsData,
    error: comicsError,
    isLoading: comicsLoading,
    hasNextPage,
    isFetchingNextPage,
    fetchNextPage,
  } = useInfiniteGetComicsForDateQuery({ first: PAGE_SIZE, date }, comicsPaging(date));

  useEffect(() => {
    if (hasNextPage && !isFetchingNextPage && !comicsError) {
      fetchNextPage();
    }
  }, [hasNextPage, isFetchingNextPage, comicsError, fetchNextPage]);

  const { data: prefsData, isLoading: prefsLoading } = useGetUserPreferencesQuery(
    undefined,
    { staleTime: 5 * 60 * 1000 },
  );

  const comics = useMemo((): GridComic[] => {
    if (!comicsData || !prefsData?.preferences) return [];

    const favorites = new Set(prefsData.preferences.favoriteComics ?? []);

    const allComics: GridComic[] = comicsData.pages
      .flatMap((page) => page.comics.edges)
      .map((edge) => {
        const node = edge.node;
        return {
          id: node.id,
          name: node.name,
          avatarUrl: node.avatarUrl ?? null,
          oldest: node.oldest ?? null,
          newest: node.newest ?? null,
          strip: node.strip
            ? {
                date: node.strip.date,
                available: node.strip.available,
                imageUrl: node.strip.imageUrl ?? null,
                width: node.strip.width ?? null,
                height: node.strip.height ?? null,
                transcript: node.strip.transcript ?? null,
                altText: node.strip.altText ?? null,
              }
            : null,
        };
      })
      .sort(compareByName);

    if (navMode === 'favorites') {
      return allComics.filter((c) => favorites.has(c.id));
    }
    return allComics;
  }, [comicsData, prefsData, navMode]);

  // Prefetch adjacent dates for instant Left/Right navigation
  useEffect(() => {
    const prefetchDate = (d: string) => {
      queryClient.prefetchInfiniteQuery({
        ...comicsPaging(d),
        queryFn: ({ pageParam }) =>
          useGetComicsForDateQuery.fetcher({ first: PAGE_SIZE, date: d, ...pageParam })(),
        pages: Number.MAX_SAFE_INTEGER,
      });
    };

    prefetchDate(shiftIsoDate(date, -1));
    if (date < todayIsoDate()) prefetchDate(shiftIsoDate(date, 1));
  }, [date, queryClient]);

  const goToDate = useCallback(
    (newDate: string) => {
      const latest = todayIsoDate();
      router.replace(`/read?date=${newDate > latest ? latest : newDate}`, { scroll: false });
    },
    [router],
  );

  const oldest = useMemo(
    () =>
      comics
        .map((c) => c.oldest)
        .filter((d): d is string => d !== null)
        .sort()[0] ?? null,
    [comics],
  );
  const canGoPrevious = !oldest || date > oldest;
  const canGoNext = date < today;

  const goToNextDate = useCallback(() => {
    if (canGoNext) goToDate(shiftIsoDate(date, 1));
  }, [canGoNext, date, goToDate]);

  const goToPreviousDate = useCallback(() => {
    if (canGoPrevious) goToDate(shiftIsoDate(date, -1));
  }, [canGoPrevious, date, goToDate]);

  const goToToday = useCallback(() => {
    goToDate(todayIsoDate());
  }, [goToDate]);

  const goToOldest = useCallback(() => {
    if (oldest) goToDate(oldest);
  }, [oldest, goToDate]);

  const { goToRandom: goToRandomOfComic, isLoadingRandom } = useRandomStrip(goToDate);
  const goToRandom = useCallback(() => {
    const comic = comics[Math.floor(Math.random() * comics.length)];
    if (comic) goToRandomOfComic(comic.id);
  }, [comics, goToRandomOfComic]);

  // Partial lists would make comics appear one page at a time
  const isLoading = prefsLoading || (!comicsError && (comicsLoading || !!hasNextPage));

  return useMemo(
    () => ({
      date,
      comics,
      isLoading,
      oldest,
      today,
      canGoPrevious,
      canGoNext,
      goToDate,
      goToNextDate,
      goToPreviousDate,
      goToToday,
      goToOldest,
      goToRandomOfComic,
      goToRandom,
      isLoadingRandom,
    }),
    [date, comics, isLoading, oldest, today, canGoPrevious, canGoNext, goToDate, goToNextDate, goToPreviousDate, goToToday, goToOldest, goToRandomOfComic, goToRandom, isLoadingRandom],
  );
}
