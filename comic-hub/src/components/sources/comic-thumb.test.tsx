import { screen } from '@testing-library/react';
import { ComicThumb } from './comic-thumb';
import { imageSrc, renderWithProviders } from '@/test/test-utils';

describe('ComicThumb', () => {
  it('shows the picture when there is one', () => {
    renderWithProviders(<ComicThumb name="Peanuts" src="/api/v1/sources/gocomics/thumbnails/peanuts" />);

    expect(imageSrc(screen.getByRole('presentation', { hidden: true }))).toBe('/api/v1/sources/gocomics/thumbnails/peanuts');
  });

  it('shows initials, and a spinner while the picture downloads', () => {
    renderWithProviders(<ComicThumb name="Peanuts" pending />);

    expect(screen.getByText('PE')).toBeInTheDocument();
    expect(screen.getByText('Downloading picture')).toBeInTheDocument();
  });
});
