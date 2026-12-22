// The real TanStack Query: what happens in the browser to a strip window the server streamed and failed to fetch.
import { dehydrate, hydrate, InfiniteQueryObserver, noop, QueryClient } from '@tanstack/react-query';
import { useGetStripWindowQuery, useInfiniteGetStripWindowQuery, type GetStripWindowQuery } from '@/generated/graphql';
import { setStripWindowDefaults, STRIP_WINDOW_OPTIONS, stripWindowVariables } from './reader-window';

const variables = stripWindowVariables(42, '2026-03-05');
const queryKey = useInfiniteGetStripWindowQuery.getKey(variables);
const answer = { comic: { name: 'Garfield', oldest: '2026-03-05', newest: '2026-03-05', stripWindow: [] } };

/** Hydrates a pending window, mounts the reader's observer on it, and only then fails the server's request. */
async function failWhileObserved(prepare: (queryClient: QueryClient) => void) {
  let fail!: (error: Error) => void;
  const server = new QueryClient();
  server.infiniteQuery({ ...STRIP_WINDOW_OPTIONS, queryKey, queryFn: () => new Promise<GetStripWindowQuery>((_, reject) => { fail = reject; }) })
    .catch(noop);
  const state = dehydrate(server, { shouldDehydrateQuery: () => true });

  const browser = new QueryClient({ defaultOptions: { queries: { retryDelay: 1 } } });
  prepare(browser);
  hydrate(browser, state);
  const observer = new InfiniteQueryObserver(browser, {
    ...STRIP_WINDOW_OPTIONS,
    queryKey,
    // As useInfiniteGetStripWindowQuery does
    queryFn: ({ pageParam }) => useGetStripWindowQuery.fetcher({ ...variables, ...pageParam })(),
  });
  const unsubscribe = observer.subscribe(noop);
  fail(new Error('down'));
  await vi.waitFor(() => expect(observer.getCurrentResult().isFetching).toBe(false));
  unsubscribe();
  return observer.getCurrentResult();
}

describe('a streamed strip window that failed', () => {
  beforeEach(() => {
    vi.spyOn(global, 'fetch').mockImplementation(async () => Response.json({ data: answer }));
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('is fetched by the browser', async () => {
    const result = await failWhileObserved(setStripWindowDefaults);

    expect(result.data?.pages).toEqual([answer]);
    expect(global.fetch).toHaveBeenCalledOnce();
    const [url, init] = vi.mocked(global.fetch).mock.calls[0];
    expect(url).toBe('/api/graphql');
    expect(JSON.parse(init!.body as string)).toMatchObject({ operationName: 'GetStripWindow', variables });
  });

  // If this starts failing after an upgrade, TanStack Query retries by itself and setStripWindowDefaults can go
  it('is never asked for without the default queryFn', async () => {
    const result = await failWhileObserved(noop);

    expect(result.isError).toBe(true);
    expect(global.fetch).not.toHaveBeenCalled();
  });
});
