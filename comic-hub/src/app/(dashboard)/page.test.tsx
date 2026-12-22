import { QueryClient } from '@tanstack/react-query';
import { cookies, headers } from 'next/headers';
import DashboardPage from './page';
import { useInfiniteGetComicsQuery } from '@/generated/graphql';
import { ALL_COMICS_VARIABLES } from '@/lib/all-comics-query';
import { mockCookieStore } from '@/test/mock-cookies';
import { renderWithProviders, screen } from '@/test/test-utils';

vi.mock('next/headers', () => ({ cookies: vi.fn(), headers: vi.fn() }));

vi.mock('@/components/dashboard/dashboard-client', () => ({
  DashboardClient: () => <div data-testid="dashboard-client" />,
}));

function comicsResponse(id: number, endCursor: string | null) {
  const pageInfo = { hasNextPage: endCursor !== null, endCursor };
  const node = { id, name: `Comic ${id}` };
  return new Response(JSON.stringify({ data: { comics: { edges: [{ node }], pageInfo } } }));
}

function requestHeaders(init: Record<string, string> = {}) {
  vi.mocked(headers).mockResolvedValue(new Headers(init) as Awaited<ReturnType<typeof headers>>);
}

async function renderPage() {
  const rendered = renderWithProviders(await DashboardPage(), { queryClient: new QueryClient() });
  const key = useInfiniteGetComicsQuery.getKey(ALL_COMICS_VARIABLES);
  return { ...rendered, comics: () => rendered.queryClient.getQueryData(key) };
}

describe('DashboardPage', () => {
  beforeEach(() => {
    mockCookieStore({ 'comic-hub-jwt': 'test-jwt' });
    requestHeaders();
    vi.spyOn(console, 'log').mockImplementation(() => {});
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.mocked(cookies).mockReset();
    vi.mocked(headers).mockReset();
  });

  it('prefetches every page of comics for DashboardClient', async () => {
    const fetchSpy = vi.spyOn(global, 'fetch')
      .mockResolvedValueOnce(comicsResponse(1, 'c1'))
      .mockResolvedValueOnce(comicsResponse(2, null));

    const { comics } = await renderPage();

    expect(screen.getByTestId('dashboard-client')).toBeInTheDocument();
    expect(fetchSpy.mock.calls.map(([, init]) => JSON.parse(init!.body as string).variables)).toEqual([
      { first: 50 },
      { first: 50, after: 'c1' },
    ]);
    expect(comics()).toMatchObject({ pageParams: [{}, { after: 'c1' }] });
  });

  it.each<[string, Record<string, string>, number]>([
    ['a page load', { 'sec-fetch-dest': 'document' }, 1],
    ['a request without Sec-Fetch-Dest', {}, 1],
    ['an in-app navigation', { 'sec-fetch-dest': 'empty' }, 0],
  ])('renders DashboardClient for %s', async (_name, init, requests) => {
    requestHeaders(init);
    const fetchSpy = vi.spyOn(global, 'fetch').mockResolvedValue(comicsResponse(1, null));

    const { comics } = await renderPage();

    expect(screen.getByTestId('dashboard-client')).toBeInTheDocument();
    expect(fetchSpy).toHaveBeenCalledTimes(requests);
    expect(comics() === undefined).toBe(requests === 0);
  });

  it('asks the API for nothing without a token', async () => {
    mockCookieStore({});
    const fetchSpy = vi.spyOn(global, 'fetch');

    await renderPage();

    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it('still renders DashboardClient, with nothing hydrated, when a page fails', async () => {
    vi.spyOn(global, 'fetch')
      .mockResolvedValueOnce(comicsResponse(1, 'c1'))
      .mockResolvedValueOnce(new Response('down', { status: 502 }));

    const { comics } = await renderPage();

    expect(screen.getByTestId('dashboard-client')).toBeInTheDocument();
    expect(comics()).toBeUndefined();
  });
});
