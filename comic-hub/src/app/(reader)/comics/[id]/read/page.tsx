import { Suspense } from 'react';
import { OpeningStripPreload, type OpeningStrip } from '@/components/reader/opening-strip-preload';
import { ReaderClient } from '@/components/reader/reader-client';
import { StripHydration } from '@/components/reader/strip-hydration';
import {
  GetStripWindowDocument,
  useGetStripWindowQuery,
  useInfiniteGetStripWindowQuery,
  type GetStripWindowQuery,
} from '@/generated/graphql';
import { serverGraphql } from '@/lib/auth/graphql-server';
import { streamState } from '@/lib/query-prefetch';
import {
  lastReadDate,
  latestStripVariables,
  STRIP_WINDOW_OPTIONS,
  stripWindowVariables,
  urlStripDate,
} from '@/lib/reader-window';
import { getUserPreferences } from '@/lib/server-queries';
import ReaderLoading from './loading';

interface ReaderPageProps {
  params: Promise<{ id: string }>;
  searchParams: Promise<{ date?: string | string[] }>;
}

const fetchStripWindow = (variables: Record<string, unknown>) =>
  serverGraphql<GetStripWindowQuery>(GetStripWindowDocument.toString(), variables);

const findStrip = (comic: GetStripWindowQuery['comic'], date: string | null | undefined) =>
  comic?.stripWindow.find((strip) => strip.date === date);

/**
 * Starts what useReader will ask for. The page waits for the saved position but not for the strips: they reach
 * the browser in the page's stream. `opening` is the strip the reader will open on, undefined if that fails.
 */
async function streamReader(comicId: number, urlDate: string | undefined) {
  let opening: Promise<OpeningStrip | undefined> | undefined;
  const state = await streamState(async (queryClient) => {
    const anchor = urlDate ?? lastReadDate(await getUserPreferences(), comicId);
    if (!anchor) {
      // The window's key needs the newest date, so this streams its lookup and the browser asks for the window
      const variables = latestStripVariables(comicId);
      const latest = queryClient.query({
        queryKey: useGetStripWindowQuery.getKey(variables),
        queryFn: () => fetchStripWindow(variables),
      });
      opening = latest.then(
        ({ comic }) => findStrip(comic, comic?.newest),
        () => undefined,
      );
      return [latest];
    }

    const variables = stripWindowVariables(comicId, anchor);
    const strips = queryClient.infiniteQuery({
      ...STRIP_WINDOW_OPTIONS,
      queryKey: useInfiniteGetStripWindowQuery.getKey(variables),
      queryFn: ({ pageParam }) => fetchStripWindow({ ...variables, ...pageParam }),
    });
    opening = strips.then(
      ({ pages }) => findStrip(pages[0].comic, anchor),
      () => undefined,
    );
    return [strips];
  });
  return { state, opening };
}

export default async function ReaderPage({ params, searchParams }: ReaderPageProps) {
  const comicId = Number.parseInt((await params).id, 10);
  // A repeated ?date= reads as its first value, as useSearchParams().get does
  const urlDate = urlStripDate([(await searchParams).date].flat()[0]);
  const reader = Number.isNaN(comicId) ? undefined : await streamReader(comicId, urlDate);

  return (
    <StripHydration state={reader?.state}>
      {reader?.opening && (
        // Its own boundary, so the preload goes out as soon as the strip is known
        <Suspense fallback={null}>
          <OpeningStripPreload strip={reader.opening} />
        </Suspense>
      )}
      <Suspense fallback={<ReaderLoading />}>
        <ReaderClient />
      </Suspense>
    </StripHydration>
  );
}
