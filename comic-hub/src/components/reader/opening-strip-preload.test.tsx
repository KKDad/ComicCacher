import { preload } from 'react-dom';
import { render } from '@testing-library/react';
import { OpeningStripPreload, type OpeningStrip } from './opening-strip-preload';

vi.mock('react-dom', async (importOriginal) => ({ ...(await importOriginal<typeof import('react-dom')>()), preload: vi.fn() }));

const strip = (overrides: Partial<OpeningStrip>): OpeningStrip => ({
  date: '2026-03-05', available: true, imageUrl: '/api/v1/comics/42/strip/2026-03-05',
  width: 900, height: 300, transcript: null, altText: null, images: [], ...overrides,
});

describe('OpeningStripPreload', () => {
  afterEach(() => {
    vi.mocked(preload).mockClear();
  });

  it.each<[string, OpeningStrip | undefined, number]>([
    ['preloads an available strip', strip({}), 1],
    ['preloads nothing for an unavailable strip', strip({ available: false }), 0],
    ['preloads nothing for a strip without an image', strip({ imageUrl: null }), 0],
    ['preloads nothing when there is no strip', undefined, 0],
  ])('%s', async (_name, opening, preloads) => {
    render(await OpeningStripPreload({ strip: Promise.resolve(opening) }));

    expect(preload).toHaveBeenCalledTimes(preloads);
  });
});
