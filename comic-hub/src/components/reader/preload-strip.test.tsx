import { renderToString } from 'react-dom/server';
import { PreloadStrip } from './preload-strip';
import { OPENING_STRIP_SIZES } from './strip-sizes';

describe('PreloadStrip', () => {
  it('puts a preload for the strip in the server HTML, as the readers will ask for it', () => {
    const html = renderToString(<PreloadStrip src="/api/v1/comics/42/strip/2026-03-05" />);
    const link = new DOMParser().parseFromString(html, 'text/html').querySelector('link[rel="preload"]')!;

    expect(link.getAttribute('as')).toBe('image');
    expect(link.getAttribute('imagesrcset')).toContain('2026-03-05&w=640&q=75 640w');
    expect(link.getAttribute('imagesizes')).toBe(OPENING_STRIP_SIZES);
    expect(link.getAttribute('fetchpriority')).toBe('high');
  });
});
