import { cookies } from 'next/headers';
import { getUserPreferences, prefetchPreferences } from './server-queries';
import { mockCookieStore } from '@/test/mock-cookies';

vi.mock('next/headers', () => ({ cookies: vi.fn(), headers: vi.fn(async () => new Headers()) }));

// Outside a server render cache() does nothing: stand in for it, keyed on the arguments as React's is
vi.mock('react', async (importOriginal) => ({
  ...(await importOriginal<typeof import('react')>()),
  cache: <A extends unknown[], R>(fn: (...args: A) => R) => {
    const calls: Array<{ args: A; result: R }> = [];
    return (...args: A) => {
      const hit = calls.find((c) => c.args.length === args.length && c.args.every((arg, i) => arg === args[i]));
      if (hit) return hit.result;
      const result = fn(...args);
      calls.push({ args, result });
      return result;
    };
  },
}));

describe('preferences on the server', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.mocked(cookies).mockReset();
  });

  it('asks the API once for the layout and the page', async () => {
    mockCookieStore({ 'comic-hub-jwt': 'test-jwt' });
    vi.spyOn(console, 'log').mockImplementation(() => {});
    const fetchSpy = vi.spyOn(global, 'fetch').mockResolvedValue(Response.json({ data: { preferences: null } }));

    await prefetchPreferences();
    await getUserPreferences();

    expect(fetchSpy).toHaveBeenCalledOnce();
  });
});
