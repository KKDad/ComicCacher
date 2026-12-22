import { render, screen } from '@testing-library/react';
import ComicDetailPage from './page';
import { getComic } from '@/lib/server-queries';
import type { GetComicQuery } from '@/generated/graphql';
import { imageSrc } from '@/test/test-utils';

vi.mock('@/lib/server-queries', () => ({
  getComic: vi.fn(),
}));

const comic: NonNullable<GetComicQuery['comic']> = {
  id: 1,
  name: 'Garfield',
  description: 'A lazy cat comic',
  author: 'Jim Davis',
  source: 'gocomics',
  sourceIdentifier: 'garfield',
  oldest: '1978-06-19',
  newest: '2024-01-15',
  avatarUrl: 'https://example.com/garfield.png',
  lastStrip: {
    date: '2024-01-15',
    imageUrl: 'https://example.com/strip.png',
    width: null,
    height: null,
  },
  firstStrip: null,
};

async function renderPage(id = '1') {
  return render(await ComicDetailPage({ params: Promise.resolve({ id }) }));
}

describe('ComicDetailPage', () => {
  beforeEach(() => {
    vi.mocked(getComic).mockResolvedValue({ comic });
  });

  afterEach(() => {
    vi.resetAllMocks();
  });

  it('looks up the comic in the URL', async () => {
    await renderPage('7');
    expect(getComic).toHaveBeenCalledWith(7);
  });

  it.each([
    ['the comic is unknown', '1', () => vi.mocked(getComic).mockResolvedValue({ comic: null })],
    ['the lookup fails', '1', () => vi.mocked(getComic).mockRejectedValue(new Error('401'))],
    ['the id is not a number', 'abc', () => {}],
  ])('shows the failure card with a way back when %s', async (_case, id, arrange) => {
    arrange();
    await renderPage(id);
    expect(screen.getByText('Failed to load comic details')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /browse comics/i })).toHaveAttribute('href', '/comics');
  });

  it('makes no request for an id that is not a number', async () => {
    await renderPage('abc');
    expect(getComic).not.toHaveBeenCalled();
  });

  it.each(['Garfield', 'Jim Davis', '1978–2024', 'A lazy cat comic', 'gocomics'])('renders %s', async (text) => {
    await renderPage();
    expect(screen.getByText(text, { exact: false })).toBeInTheDocument();
  });

  it('renders avatar image', async () => {
    await renderPage();
    expect(imageSrc(screen.getByAltText('Garfield'))).toBe('https://example.com/garfield.png');
  });

  it('renders latest strip section', async () => {
    await renderPage();
    expect(screen.getByText('Latest Strip')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Read latest strip' })).toHaveAttribute('href', '/comics/1/read?date=2024-01-15');
  });

  it('labels the icon-only back link', async () => {
    await renderPage();
    expect(screen.getByRole('link', { name: 'Back to comics list' })).toHaveAttribute('href', '/comics');
  });

  it('renders initial fallback when no avatar', async () => {
    vi.mocked(getComic).mockResolvedValue({ comic: { ...comic, avatarUrl: null } });
    await renderPage();
    expect(screen.getByText('G')).toBeInTheDocument();
  });
});
