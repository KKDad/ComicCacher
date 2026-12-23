import type { GetStripWindowQuery } from '@/generated/graphql';
import { lastReadDate, STRIP_WINDOW_OPTIONS, urlStripDate } from './reader-window';

describe('urlStripDate', () => {
  // Late evening in Toronto (the test zone), already the next day in UTC
  beforeEach(() => {
    vi.useFakeTimers({ now: new Date('2026-03-18T02:00:00Z') });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it.each(['2026-03-17', '2024-02-29', '1989-04-16', '2026-03-18', '2026-03-19'])('accepts %s', (date) => {
    expect(urlStripDate(date)).toBe(date);
  });

  it.each([
    '2026-02-30', '2026-02-29', '2026-13-01', '2026-3-1', '2026-03-01T00:00:00Z', 'abc', 'NaN-NaN-NaN', '', null, undefined,
    '2026-03-20', '9999-12-31',
  ])('ignores %s', (date) => {
    expect(urlStripDate(date)).toBeUndefined();
  });
});

describe('lastReadDate', () => {
  const preferences = {
    preferences: {
      username: 'reader', favoriteComics: [], displaySettings: {},
      lastReadDates: [{ comicId: 1, date: '2026-01-05' }],
    },
  };

  it.each([
    ['the comic has a position', preferences, 1, '2026-01-05'],
    ['the comic has none', preferences, 2, undefined],
    ['there are no preferences', { preferences: null }, 1, undefined],
    ['they have not loaded', undefined, 1, undefined],
  ])('when %s', (_name, data, comicId, expected) => {
    expect(lastReadDate(data, comicId)).toBe(expected);
  });
});

describe('strip window paging', () => {
  function page(dates: string[], oldest: string | null, newest: string | null): GetStripWindowQuery {
    const stripWindow = dates.map((date) => ({
      date, available: true, imageUrl: null, width: null, height: null, transcript: null, altText: null, images: [],
    }));
    return { comic: { id: 1, name: 'Freefall', oldest, newest, avatarUrl: null, stripWindow } };
  }

  it.each([
    ['there are strips either side', page(['2026-01-02', '2026-01-03'], '2026-01-01', '2026-01-04'), '2026-01-02', '2026-01-03'],
    ['the window reaches both ends', page(['2026-01-01', '2026-01-04'], '2026-01-01', '2026-01-04'), undefined, undefined],
    ['the window is empty', page([], '2026-01-01', '2026-01-04'), undefined, undefined],
    ['the comic has no dates', page(['2026-01-02'], null, null), undefined, undefined],
    ['the comic is unknown', { comic: null }, undefined, undefined],
  ])('when %s', (_name, data, previous, next) => {
    expect(STRIP_WINDOW_OPTIONS.getPreviousPageParam(data)?.center).toBe(previous);
    expect(STRIP_WINDOW_OPTIONS.getNextPageParam(data)?.center).toBe(next);
  });
});
