'use client';

import { useMemo } from 'react';
import { useGetStripAvailabilityQuery } from '@/generated/graphql';
import { parseDate, toIsoDate } from '@/lib/date-utils';

/** The backend answers `strips(dates:)` for at most 30 dates; a longer month takes two. */
const MAX_DATES = 30;

interface UseMissingDatesOptions {
  /** Unset to ask for nothing. */
  comicId?: number;
  /** Any day in the month to check. */
  month: Date;
  oldest: string | null;
  newest: string | null;
}

/**
 * The days of a month, between a comic's first and newest strips, that have no strip.
 * Empty until the answer arrives, so the calendar never greys a day it hasn't checked.
 */
export function useMissingDates({ comicId, month, oldest, newest }: UseMissingDatesOptions): Date[] {
  const year = month.getFullYear();
  const monthIndex = month.getMonth();
  const dates = useMemo(() => {
    const days = new Date(year, monthIndex + 1, 0).getDate();
    return Array.from({ length: days }, (_, i) => toIsoDate(new Date(year, monthIndex, i + 1))).filter(
      (d) => (!oldest || d >= oldest) && (!newest || d <= newest),
    );
  }, [year, monthIndex, oldest, newest]);

  const enabled = comicId !== undefined && dates.length > 0;
  const { data } = useGetStripAvailabilityQuery(
    { comicId: comicId ?? 0, early: dates.slice(0, MAX_DATES), late: dates.slice(MAX_DATES) },
    { enabled, staleTime: 5 * 60 * 1000 },
  );

  return useMemo(
    () =>
      [...(data?.comic?.early ?? []), ...(data?.comic?.late ?? [])]
        .filter((s) => !s.available)
        .map((s) => parseDate(s.date)),
    [data],
  );
}
