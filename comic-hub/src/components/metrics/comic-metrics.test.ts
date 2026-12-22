import { mergeComicMetrics } from './comic-metrics';

const stored = { comicId: 1, source: 'gocomics', comicName: 'MotherGoose&Grimm', totalBytes: 1000, imageCount: 10 };
const accessed = { comicId: 1, source: 'gocomics', comicName: 'Mother Goose & Grimm', accessCount: 1, averageAccessTimeMs: 10, lastAccessed: '2026-01-01T00:00:00Z' };

describe('mergeComicMetrics', () => {
  it.each([
    ['by id', accessed],
    ['by name when one has no id', { ...accessed, comicId: null, source: null }],
  ])('joins storage and access %s, under the display name', (_how, access) => {
    expect(mergeComicMetrics([stored], [access])).toEqual([
      {
        comicId: 1,
        source: 'gocomics',
        comicName: 'Mother Goose & Grimm',
        imageCount: 10,
        totalBytes: 1000,
        accessCount: 1,
        averageAccessTimeMs: 10,
        lastAccessed: '2026-01-01T00:00:00Z',
      },
    ]);
  });

  it('adds up rows for one comic, weighting the average by accesses and keeping the latest access', () => {
    const later = { ...accessed, accessCount: 3, averageAccessTimeMs: 30, lastAccessed: '2026-02-01T00:00:00Z' };

    const [row] = mergeComicMetrics([stored, stored], [later, accessed]);

    expect(row).toMatchObject({ imageCount: 20, totalBytes: 2000, accessCount: 4, averageAccessTimeMs: 25, lastAccessed: '2026-02-01T00:00:00Z' });
  });
});
