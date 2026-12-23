import { stackedHeight } from './strip-size';

describe('stackedHeight', () => {
  it.each([
    [{ width: 900, height: 300, extraImages: [] }, 200],
    [{ width: null, height: null, extraImages: [] }, 200],
    [{ width: 900, height: 300, extraImages: [{ width: 600, height: 1200 }, { width: null, height: null }] }, 1600],
  ])('measures %o', (strip, height) => {
    expect(stackedHeight(strip, 600)).toBe(height);
  });
});
