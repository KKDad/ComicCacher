import { describeArchive, describeArchives } from './archive-text';

describe('describeArchive', () => {
  it.each([
    [{ status: 'OFF', copiedFromDev: false, stripsLeft: null, stripsGivenUp: 3 } as const, null],
    [{ status: 'IN_PROGRESS', copiedFromDev: false, stripsLeft: 3120, stripsGivenUp: 0 } as const, 'Full archive: 3,120 strips left'],
    [{ status: 'IN_PROGRESS', copiedFromDev: false, stripsLeft: 1, stripsGivenUp: 2 } as const, 'Full archive: 1 strip left · 2 strips skipped'],
    [{ status: 'IN_PROGRESS', copiedFromDev: false, stripsLeft: null, stripsGivenUp: 0 } as const, 'Full archive: waiting to learn where the comic starts'],
    [{ status: 'COMPLETE', copiedFromDev: false, stripsLeft: 0, stripsGivenUp: 1 } as const, 'Full archive complete · 1 strip skipped'],
    [{ status: 'COMPLETE', copiedFromDev: true, stripsLeft: 0, stripsGivenUp: 0 } as const, 'Full archive complete, copied from dev'],
    [{ status: 'IN_PROGRESS', copiedFromDev: true, stripsLeft: 9, stripsGivenUp: 0 } as const, 'Full archive: copied from dev once it is complete there'],
  ])('describes %o', (archive, text) => {
    expect(describeArchive(archive)).toBe(text);
  });
});

describe('describeArchives', () => {
  const done = { status: 'COMPLETE', copiedFromDev: false, stripsLeft: 0, stripsGivenUp: 1 } as const;
  const waiting = { status: 'IN_PROGRESS', copiedFromDev: false, stripsLeft: null, stripsGivenUp: 0 } as const;

  it.each([
    [[], null],
    [[done, done], 'Full archive complete · 2 strips skipped'],
    [[done, waiting, { status: 'IN_PROGRESS', copiedFromDev: false, stripsLeft: 40, stripsGivenUp: 0 } as const], 'Full archive: 40 strips left · 1 strip skipped'],
    [[waiting], 'Full archive: waiting to learn where the comic starts'],
  ])('adds up %o', (archives, text) => {
    expect(describeArchives(archives)).toBe(text);
  });
});
