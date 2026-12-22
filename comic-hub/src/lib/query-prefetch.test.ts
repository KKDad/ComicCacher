import { cookies } from 'next/headers';
import { prefetchState } from './query-prefetch';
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
