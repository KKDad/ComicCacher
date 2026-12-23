// The real useReader over what the server streams: the streamed keys must be the ones it asks for.
import { HydrationBoundary, QueryClient } from '@tanstack/react-query';
import { cookies } from 'next/headers';
import { useParams } from 'next/navigation';
import ReaderPage from './page';
import { setStripWindowDefaults } from '@/lib/reader-window';
import { prefetchPreferences } from '@/lib/server-queries';
import { mockCookieStore } from '@/test/mock-cookies';
import { mockSearchParams } from '@/test/mock-next';
import { renderWithProviders, screen } from '@/test/test-utils';

vi.mock('next/headers', () => ({ cookies: vi.fn(), headers: vi.fn(async () => new Headers()) }));

// An async server component, which the DOM renderer can't render: keep the promise it was given instead
const preloadStrip = vi.hoisted(() => ({ current: undefined as Promise<{ date: string; available: boolean } | undefined> | undefined }));
vi.mock('@/components/reader/opening-strip-preload', () => ({
  OpeningStripPreload: ({ strip }: { strip: Promise<{ date: string; available: boolean } | undefined> }) => {
    preloadStrip.current = strip;
    return null;
  },
}));

// Stands in for the reader's layouts, which need a measured viewport
vi.mock('@/components/reader/comic-reader', async () => {
  const { useReader } = await import('@/hooks/use-reader');
  return {
    ComicReader: ({ comicId, initialDate }: { comicId: number; initialDate?: string }) => {
      const { strips, currentIndex, isLoading } = useReader({ comicId, initialDate, mode: 'scroll' });
      return <p>{isLoading ? 'loading' : `reading ${strips[currentIndex].date} of ${strips.length}`}</p>;
    },
  };
});

const NEWEST = '2026-03-20';
const DATES = ['2026-03-05', '2026-03-10', NEWEST];
const LAST_READ = '2026-03-10';

interface ApiOptions {
  lastRead?: string;
  unavailable?: boolean;
}

/** A fake API: answers both queries, for the server and, through /api/graphql, the browser. */
function mockApi({ lastRead, unavailable = false }: ApiOptions = {}) {
  const calls: Array<{ fromBrowser: boolean; operationName: string; variables?: Record<string, unknown> }> = [];
  const fetchSpy = vi.spyOn(global, 'fetch').mockImplementation(async (url, init) => {
    const request = JSON.parse(init!.body as string);
    calls.push({ fromBrowser: url === '/api/graphql', ...request });
    if (request.operationName === 'GetUserPreferences') {
      const lastReadDates = lastRead ? [{ comicId: 42, date: lastRead }] : [];
      return Response.json({ data: { preferences: { favoriteComics: [], lastReadDates } } });
    }
    const { center, before, after } = request.variables;
    const earlier = DATES.filter((d) => d < center).slice(-before);
    const dates = [...(before ? earlier : []), center, ...DATES.filter((d) => d > center).slice(0, after)];
    const stripWindow = dates.map((date) => {
      const available = !unavailable && DATES.includes(date);
      return { date, available, imageUrl: available ? `/api/v1/comics/42/strip/${date}` : null, images: [] };
    });
    return Response.json({ data: { comic: { name: 'Garfield', oldest: DATES[0], newest: NEWEST, stripWindow } } });
  });
  const requests = (fromBrowser: boolean) => calls.filter((c) => c.fromBrowser === fromBrowser);
  return { fetchSpy, server: () => requests(false), browser: () => requests(true) };
}

async function renderPage({ id = '42', date }: { id?: string; date?: string | string[] } = {}) {
  preloadStrip.current = undefined;
  vi.mocked(useParams).mockReturnValue({ id });
  const first = [date].flat()[0];
  mockSearchParams(first === undefined ? {} : { date: first });
  const page = await ReaderPage({ params: Promise.resolve({ id }), searchParams: Promise.resolve({ date }) });
  const preferences = await prefetchPreferences();
  // As in Providers: data this fresh isn't fetched again on mount
  const queryClient = new QueryClient({ defaultOptions: { queries: { staleTime: 60 * 1000 } } });
  setStripWindowDefaults(queryClient);
  return () =>
    renderWithProviders(
      // As in the (reader) layout
      <HydrationBoundary state={preferences}>{page}</HydrationBoundary>,
      { queryClient },
    );
}

const window10 = (center: string) => ({ comicId: 42, center, before: 10, after: 10 });
const latestLookup = { comicId: 42, center: '9999-12-31', before: 2, after: 0 };

describe('ReaderPage', () => {
  beforeEach(() => {
    mockCookieStore({ 'comic-hub-jwt': 'test-jwt' });
    vi.spyOn(console, 'log').mockImplementation(() => {});
    window.history.replaceState(null, '', '/comics/42/read');
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.mocked(cookies).mockReset();
  });

  // The layout's prefetch in renderPage reads the preferences too
  const prefs = undefined;

  it.each<[string, { date?: string | string[] }, string | undefined, string, unknown[], unknown[]]>([
    ['a URL date', { date: '2026-03-05' }, LAST_READ, '2026-03-05', [prefs, window10('2026-03-05')], []],
    ['a repeated URL date', { date: ['2026-03-05', NEWEST] }, LAST_READ, '2026-03-05', [prefs, window10('2026-03-05')], []],
    ['the last-read position', {}, LAST_READ, LAST_READ, [prefs, prefs, window10(LAST_READ)], []],
    ['an invalid URL date', { date: 'abc' }, LAST_READ, LAST_READ, [prefs, prefs, window10(LAST_READ)], []],
    ['neither', {}, undefined, NEWEST, [prefs, prefs, latestLookup], [window10(NEWEST)]],
  ])('streams what the reader asks for with %s', async (_name, search, lastRead, opening, fromServer, fromBrowser) => {
    const api = mockApi({ lastRead });
    const render = await renderPage(search);

    render();

    expect(await screen.findByText(new RegExp(`^reading ${opening} of`))).toBeInTheDocument();
    expect(api.server().map((r) => r.variables)).toEqual(expect.arrayContaining(fromServer));
    expect(api.server()).toHaveLength(fromServer.length);
    expect(api.browser().map((r) => r.variables)).toEqual(fromBrowser);
    await expect(preloadStrip.current).resolves.toMatchObject({ date: opening, available: true });
  });

  it('does not wait for the strips', async () => {
    const { fetchSpy } = mockApi();
    fetchSpy.mockImplementation(() => new Promise(() => {}));

    await ReaderPage({ params: Promise.resolve({ id: '42' }), searchParams: Promise.resolve({ date: '2026-03-05' }) });
  });

  it.each([
    ['a URL date', { date: '2026-03-05' }],
    ['no position', {}],
  ])('hands the preload a strip that is not available, with %s', async (_name, search) => {
    mockApi({ unavailable: true });

    (await renderPage(search))();

    await expect(preloadStrip.current).resolves.toMatchObject({ available: false });
  });

  it('streams nothing for an invalid id', async () => {
    const api = mockApi();

    await renderPage({ id: 'abc' });

    // Only the layout's prefetch
    expect(api.server().map((r) => r.operationName)).toEqual(['GetUserPreferences']);
    expect(preloadStrip.current).toBeUndefined();
  });

  it('asks the API for nothing without a token', async () => {
    mockCookieStore({});
    const { fetchSpy } = mockApi();

    await renderPage();

    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it.each([
    ['GetUserPreferences', {}],
    ['GetStripWindow', { date: '2026-03-05' }],
    ['GetStripWindow', {}],
  ])('still renders, and the browser gets the strips, when %s fails once (%o)', async (failing, search) => {
    const { fetchSpy, browser } = mockApi();
    const answer = fetchSpy.getMockImplementation()!;
    let failures = 1;
    fetchSpy.mockImplementation(async (url, init) => {
      if (failures > 0 && JSON.parse(init!.body as string).operationName === failing) {
        failures -= 1;
        return new Response('down', { status: 502 });
      }
      return answer(url, init);
    });
    const render = await renderPage(search);

    render();

    // After the default retry delay of one second
    expect(await screen.findByText(/^reading/, {}, { timeout: 3000 })).toBeInTheDocument();
    if (failing === 'GetStripWindow') {
      expect(browser().map((r) => r.operationName)).toContain('GetStripWindow');
    }
    await preloadStrip.current;
  });
});
