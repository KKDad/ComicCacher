import type { Metadata } from 'next';
import { HydrationBoundary } from '@tanstack/react-query';
import { DashboardClient } from '@/components/dashboard/dashboard-client';
import { GetComicsDocument, useInfiniteGetComicsQuery, type GetComicsQuery } from '@/generated/graphql';
import { ALL_COMICS_OPTIONS, ALL_COMICS_VARIABLES } from '@/lib/all-comics-query';
import { serverGraphql } from '@/lib/auth/graphql-server';
import { isDocumentLoad, prefetchState } from '@/lib/query-prefetch';

export const metadata: Metadata = { title: 'Home' };

export default async function DashboardPage() {
  // In-app, the browser usually has the comics cached: don't hold the navigation up to fetch them again
  const state = (await isDocumentLoad())
    ? await prefetchState((queryClient) =>
        queryClient.infiniteQuery({
          ...ALL_COMICS_OPTIONS,
          queryKey: useInfiniteGetComicsQuery.getKey(ALL_COMICS_VARIABLES),
          queryFn: ({ pageParam }) =>
            serverGraphql<GetComicsQuery>(GetComicsDocument.toString(), { ...ALL_COMICS_VARIABLES, ...pageParam }),
          // useAllComics reports loading until it has the last page
          pages: Infinity,
        }),
      )
    : undefined;

  return (
    <HydrationBoundary state={state}>
      <DashboardClient />
    </HydrationBoundary>
  );
}
