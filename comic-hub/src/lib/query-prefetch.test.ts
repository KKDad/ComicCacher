import { cookies } from 'next/headers';
import { prefetchState, streamState } from './query-prefetch';
import { mockCookieStore } from '@/test/mock-cookies';

vi.mock('next/headers', () => ({ cookies: vi.fn() }));

const succeed = (queryKey: string) => (queryClient: Parameters<Parameters<typeof prefetchState>[0]>[0]) =>
  queryClient.query({ queryKey: [queryKey], queryFn: async () => `${queryKey} data` });

describe('prefetchState', () => {
  beforeEach(() => {
    mockCookieStore({ 'comic-hub-jwt': 'test-jwt' });
  });

  afterEach(() => {
    vi.mocked(cookies).mockReset();
  });

  it('runs nothing without a token', async () => {
    mockCookieStore({});
    const prefetch = vi.fn();

    expect((await prefetchState(prefetch)).queries).toEqual([]);
    expect(prefetch).not.toHaveBeenCalled();
  });

  it('dehydrates what succeeds and leaves out what fails, without throwing', async () => {
    const state = await prefetchState(
      (queryClient) => queryClient.query({ queryKey: ['bad'], queryFn: () => Promise.reject(new Error('boom')) }),
      succeed('good'),
    );

    expect(state.queries.map((q) => [q.queryKey, q.state.data])).toEqual([[['good'], 'good data']]);
  });

  it('starts every call with an empty cache', async () => {
    await prefetchState(succeed('first'));
    const state = await prefetchState(succeed('second'));

    expect(state.queries.map((q) => q.queryKey)).toEqual([['second']]);
  });
});

describe('streamState', () => {
  beforeEach(() => {
    mockCookieStore({ 'comic-hub-jwt': 'test-jwt' });
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.mocked(cookies).mockReset();
  });

  const start = (queryClient: Parameters<Parameters<typeof streamState>[0]>[0], key: string, result: Promise<string>) =>
    queryClient.query({ queryKey: [key], queryFn: () => result });

  it('dehydrates a query that is still running, with its result to come', async () => {
    let answer!: (data: string) => void;

    const state = await streamState(async (queryClient) => [
      start(queryClient, 'slow', new Promise((resolve) => { answer = resolve; })),
    ]);

    expect(state.queries.map((q) => [q.queryKey, q.state.status])).toEqual([[['slow'], 'pending']]);
    answer('slow data');
    await expect(state.queries[0].promise).resolves.toBe('slow data');
  });

  it('rejects only the dehydrated promise when a running query fails, with its cause for the server log', async () => {
    const state = await streamState(async (queryClient) => [
      start(queryClient, 'bad', Promise.reject(new Error('502'))),
    ]);

    await expect(state.queries[0].promise).rejects.toThrow('502');
  });

  it('runs nothing without a token', async () => {
    mockCookieStore({});
    const run = vi.fn();

    expect((await streamState(run)).queries).toEqual([]);
    expect(run).not.toHaveBeenCalled();
  });

  it('does not throw when starting the queries fails', async () => {
    const state = await streamState(() => Promise.reject(new Error('boom')));

    expect(state.queries).toEqual([]);
  });
});
