// The real hooks over a server-prefetched cache: unlike dashboard-client.test.tsx, nothing generated is mocked.
import { HydrationBoundary, QueryClient } from '@tanstack/react-query';
import { DashboardClient } from './dashboard-client';
import { useGetUserPreferencesQuery, useInfiniteGetComicsQuery, type GetComicsQuery } from '@/generated/graphql';
import { ALL_COMICS_OPTIONS, ALL_COMICS_VARIABLES } from '@/lib/all-comics-query';
import { prefetchState } from '@/lib/query-prefetch';
import { mockCookieStore } from '@/test/mock-cookies';
import { mockComic, renderWithProviders, screen } from '@/test/test-utils';

vi.mock('next/headers', () => ({ cookies: vi.fn() }));

function page(id: number, name: string, endCursor: string | null): GetComicsQuery {
  return {
    comics: {
      totalCount: 2,
      edges: [{ cursor: `c${id}`, node: mockComic({ id, name, newest: '2024-01-15' }) }],
      pageInfo: { hasNextPage: endCursor !== null, hasPreviousPage: false, startCursor: null, endCursor },
    },
  };
}

describe('DashboardClient with prefetched data', () => {
  it('shows every page of comics without a request', async () => {
    mockCookieStore({ 'comic-hub-jwt': 'test-jwt' });
    const fetchSpy = vi.spyOn(global, 'fetch');
    const state = await prefetchState(
      (queryClient) => queryClient.infiniteQuery({
        ...ALL_COMICS_OPTIONS,
        queryKey: useInfiniteGetComicsQuery.getKey(ALL_COMICS_VARIABLES),
        queryFn: ({ pageParam }) => Promise.resolve(pageParam.after ? page(2, 'Peanuts', null) : page(1, 'Garfield', 'c1')),
        pages: Infinity,
      }),
      (queryClient) => queryClient.query({
        queryKey: useGetUserPreferencesQuery.getKey(),
        queryFn: () => Promise.resolve({ preferences: null }),
      }),
    );

    renderWithProviders(
      <HydrationBoundary state={state}>
        <DashboardClient />
      </HydrationBoundary>,
      // As in Providers: data this fresh isn't fetched again on mount
      { queryClient: new QueryClient({ defaultOptions: { queries: { staleTime: 60 * 1000 } } }) },
    );

    expect(screen.getByRole('link', { name: 'Garfield' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Peanuts' })).toBeInTheDocument();
    expect(fetchSpy).not.toHaveBeenCalled();
  });
});
