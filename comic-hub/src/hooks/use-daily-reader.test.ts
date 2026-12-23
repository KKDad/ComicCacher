import { renderHook } from '@testing-library/react';
import { useDailyReader } from './use-daily-reader';
import { useInfiniteGetComicsForDateQuery, useGetUserPreferencesQuery } from '@/generated/graphql';
import { mockInfiniteQueryResult } from '@/test/mock-query';
import { usePreferencesStore } from '@/stores/preferences-store';
import { useQueryClient } from '@tanstack/react-query';

type PreferencesState = ReturnType<typeof usePreferencesStore.getState>;

vi.mock('@/generated/graphql', () => ({
  useInfiniteGetComicsForDateQuery: Object.assign(vi.fn(), {
    getKey: vi.fn().mockReturnValue(['GetComicsForDate.infinite', {}]),
  }),
  useGetComicsForDateQuery: { fetcher: vi.fn().mockReturnValue(() => Promise.resolve({})) },
  useGetUserPreferencesQuery: vi.fn(),
}));

vi.mock('@tanstack/react-query', () => ({
  useQueryClient: vi.fn(),
}));

vi.mock('@/stores/preferences-store', () => ({
  usePreferencesStore: vi.fn(),
}));

const fetchRandom = vi.hoisted(() => vi.fn());
vi.mock('./use-random-strip', () => ({
  useRandomStrip: () => ({ goToRandom: fetchRandom, isLoadingRandom: false }),
}));

const mockReplace = vi.fn();
const search = vi.hoisted(() => ({ value: 'date=2026-03-29' }));
vi.mock('next/navigation', () => ({
  useRouter: () => ({ replace: mockReplace }),
  useSearchParams: () => new URLSearchParams(search.value),
}));

const mockComicsData = {
  comics: {
    edges: [
      {
        node: {
          id: 1, name: 'Garfield', avatarUrl: '/avatar/1', oldest: '2020-01-01', newest: '2026-03-29',
          strip: { date: '2026-03-29', available: true, imageUrl: '/strip/1/2026-03-29', width: 900, height: 300, transcript: null, images: [{ url: '/strip/1/2026-03-29' }, { url: '/strip/1/2026-03-29/2', width: 900, height: 1200, altText: 'Two' }] },
        },
      },
      {
        node: {
          id: 2, name: 'Dilbert', avatarUrl: '/avatar/2', oldest: '2019-01-01', newest: '2026-03-29',
          strip: { date: '2026-03-29', available: true, imageUrl: '/strip/2/2026-03-29', width: 800, height: 400, transcript: 'Hello', images: [] },
        },
      },
    ],
  },
};

type ComicsResult = Parameters<typeof mockInfiniteQueryResult>[0];

/** The hook's comics query answering with these pages. */
function mockPages(pages: unknown[] | undefined, extra: Record<string, unknown> = {}) {
  vi.mocked(useInfiniteGetComicsForDateQuery).mockReturnValue(
    mockInfiniteQueryResult({
      data: pages && { pages, pageParams: [] },
      isLoading: !pages,
      hasNextPage: false,
      isFetchingNextPage: false,
      fetchNextPage: vi.fn(),
      error: null,
      ...extra,
    } as ComicsResult) as ReturnType<typeof useInfiniteGetComicsForDateQuery>,
  );
}

const mockPrefsData = {
  preferences: {
    username: 'test',
    favoriteComics: [1],
    lastReadDates: [],
    displaySettings: null,
  },
};

describe('useDailyReader', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    search.value = 'date=2026-03-29';
    mockPages([mockComicsData]);
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue({ data: mockPrefsData, isLoading: false } as ReturnType<typeof useGetUserPreferencesQuery>);
    vi.mocked(usePreferencesStore).mockImplementation((selector) =>
      selector({ settings: { readerNavMode: 'all' } } as PreferencesState),
    );
    vi.mocked(useQueryClient).mockReturnValue({ prefetchInfiniteQuery: vi.fn() } as unknown as ReturnType<typeof useQueryClient>);
  });

  it('reads date from search params', () => {
    const { result } = renderHook(() => useDailyReader());
    expect(result.current.date).toBe('2026-03-29');
  });

  it('returns all comics sorted by name when navMode is all', () => {
    const { result } = renderHook(() => useDailyReader());
    expect(result.current.comics).toHaveLength(2);
    expect(result.current.comics[0].name).toBe('Dilbert');
    expect(result.current.comics[1].name).toBe('Garfield');
  });

  it('filters to favorites when navMode is favorites', () => {
    vi.mocked(usePreferencesStore).mockImplementation((selector) =>
      selector({ settings: { readerNavMode: 'favorites' } } as PreferencesState),
    );
    const { result } = renderHook(() => useDailyReader());
    expect(result.current.comics).toHaveLength(1);
    expect(result.current.comics[0].name).toBe('Garfield');
  });

  it('returns empty comics when data is loading', () => {
    mockPages(undefined);
    const { result } = renderHook(() => useDailyReader());
    expect(result.current.comics).toHaveLength(0);
    expect(result.current.isLoading).toBe(true);
  });

  it('exposes navigation functions', () => {
    const { result } = renderHook(() => useDailyReader());
    expect(result.current.goToDate).toBeInstanceOf(Function);
    expect(result.current.goToNextDate).toBeInstanceOf(Function);
    expect(result.current.goToPreviousDate).toBeInstanceOf(Function);
    expect(result.current.goToToday).toBeInstanceOf(Function);
  });

  it('goes to the earliest oldest date of the comics shown', () => {
    const { result } = renderHook(() => useDailyReader());
    result.current.goToOldest();
    expect(mockReplace).toHaveBeenCalledWith('/read?date=2019-01-01', { scroll: false });
  });

  it('stays put when no comics are loaded', () => {
    mockPages(undefined);
    const { result } = renderHook(() => useDailyReader());
    result.current.goToOldest();
    expect(mockReplace).not.toHaveBeenCalled();
  });

  it('maps strip data correctly', () => {
    const { result } = renderHook(() => useDailyReader());
    const garfield = result.current.comics.find((c) => c.name === 'Garfield');
    expect(garfield?.strip?.available).toBe(true);
    expect(garfield?.strip?.imageUrl).toBe('/strip/1/2026-03-29');
    expect(garfield?.strip?.width).toBe(900);
    expect(garfield?.strip?.extraImages).toEqual([{ url: '/strip/1/2026-03-29/2', width: 900, height: 1200, altText: 'Two' }]);
  });

  it('handles comics with null strip', () => {
    const dataWithNullStrip = {
      comics: {
        edges: [
          { node: { id: 1, name: 'Test', avatarUrl: null, oldest: null, newest: null, strip: null } },
        ],
      },
    };
    mockPages([dataWithNullStrip]);
    const { result } = renderHook(() => useDailyReader());
    expect(result.current.comics[0].strip).toBeNull();
  });

  it('shows every page of comics, loading until the last one arrives', () => {
    const fetchNextPage = vi.fn();
    const page = (id: number, name: string) => ({
      comics: { edges: [{ node: { id, name, avatarUrl: null, oldest: null, newest: null, strip: null } }] },
    });
    mockPages([page(1, 'Garfield')], { hasNextPage: true, fetchNextPage });
    const { result, rerender } = renderHook(() => useDailyReader());
    expect(fetchNextPage).toHaveBeenCalled();
    expect(result.current.isLoading).toBe(true);

    mockPages([page(1, 'Garfield'), page(53, 'Zits')]);
    rerender();
    expect(result.current.comics.map((c) => c.name)).toEqual(['Garfield', 'Zits']);
    expect(result.current.isLoading).toBe(false);
  });

  describe('dates', () => {
    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date'], now: new Date(2026, 2, 29) });
    });
    afterEach(() => {
      vi.useRealTimers();
    });

    it('stops at today', () => {
      const { result } = renderHook(() => useDailyReader());

      expect(result.current.canGoNext).toBe(false);
      result.current.goToNextDate();
      expect(mockReplace).not.toHaveBeenCalled();
    });

    it('shows today for a future date in the URL', () => {
      search.value = 'date=2027-01-01';
      const { result } = renderHook(() => useDailyReader());

      expect(result.current.date).toBe('2026-03-29');
      result.current.goToDate('2027-01-01');
      expect(mockReplace).toHaveBeenCalledWith('/read?date=2026-03-29', { scroll: false });
    });

    it('stops at the first strip', () => {
      search.value = 'date=2019-01-01';
      const { result } = renderHook(() => useDailyReader());

      expect(result.current.canGoPrevious).toBe(false);
      result.current.goToPreviousDate();
      expect(mockReplace).not.toHaveBeenCalled();
    });
  });

  it('picks a random day from one of the comics shown', () => {
    const { result } = renderHook(() => useDailyReader());

    result.current.goToRandom();

    expect([1, 2]).toContain(fetchRandom.mock.calls[0][0]);
  });
});
