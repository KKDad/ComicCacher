'use client';

import { useParams, useSearchParams } from 'next/navigation';
import { useGetUserPreferencesQuery } from '@/generated/graphql';
import { ComicReader } from '@/components/reader/comic-reader';
import { Skeleton } from '@/components/ui/skeleton';
import { lastReadDate, urlStripDate } from '@/lib/reader-window';

export function ReaderClient() {
  const params = useParams();
  const searchParams = useSearchParams();
  const comicId = Number.parseInt(params.id as string, 10);
  // Not a prop from the page: the reader rewrites ?date= with replaceState, and Back can restore the page
  // with the props it first had
  const dateParam = urlStripDate(searchParams.get('date'));

  const { data: prefsData, isLoading: prefsLoading } = useGetUserPreferencesQuery(
    undefined,
    { staleTime: 5 * 60 * 1000 },
  );

  // Resolve start date: URL param > last read > undefined (will use newest)
  const startDate = dateParam ?? lastReadDate(prefsData, comicId);

  if (prefsLoading && !dateParam) {
    return (
      <div className="min-h-dvh bg-canvas flex items-center justify-center">
        <div className="w-full max-w-3xl mx-auto p-4 space-y-4">
          <Skeleton className="h-8 w-48 bg-muted" />
          <Skeleton className="w-full aspect-[3/1] bg-muted" />
        </div>
      </div>
    );
  }

  return <ComicReader comicId={comicId} initialDate={startDate} />;
}
