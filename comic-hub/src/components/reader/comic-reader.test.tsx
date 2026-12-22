import { render, screen } from '@testing-library/react';
import { ComicReader } from './comic-reader';
import { useResponsiveNav } from '@/hooks/use-responsive-nav';
import { useReader } from '@/hooks/use-reader';
import { useReadingList } from '@/hooks/use-reading-list';
import { usePhoneLandscape } from '@/hooks/use-phone-landscape';

// jsdom doesn't implement scrollIntoView or IntersectionObserver
HTMLElement.prototype.scrollIntoView = vi.fn();
global.IntersectionObserver = class IntersectionObserver {
  readonly root = null;
  readonly rootMargin = '';
  readonly scrollMargin = '';
  readonly thresholds = [];
  observe() {}
  unobserve() {}
  disconnect() {}
  takeRecords() {
    return [];
  }
};

vi.mock('@/components/reader/favorite-button', () => ({
  FavoriteButton: () => null,
}));
vi.mock('@/hooks/use-responsive-nav');
vi.mock('@/hooks/use-reader');
vi.mock('@/hooks/use-reading-list');
vi.mock('@/hooks/use-phone-landscape', () => ({ usePhoneLandscape: vi.fn().mockReturnValue(false) }));
vi.mock('@/generated/graphql', () => ({
  useGetStripAvailabilityQuery: vi.fn().mockReturnValue({ data: undefined }),
  useGetStripWindowQuery: vi.fn().mockReturnValue({ data: null, isLoading: false }),
  useGetRandomStripQuery: vi.fn().mockReturnValue({ data: null, isLoading: false }),
  useUpdateLastReadMutation: vi.fn().mockReturnValue({ mutate: vi.fn() }),
  useGetUserPreferencesQuery: vi.fn().mockReturnValue({ data: null, isLoading: false }),
}));

const mockReader = {
  strips: [
    { date: '2026-03-15', available: true, imageUrl: 'https://example.com/strip.png', width: 900, height: 300, transcript: null, altText: null },
  ],
  currentIndex: 0,
  setCurrentIndex: vi.fn(),
  comicName: 'Garfield',
  oldest: '2020-01-01',
  newest: '2026-03-20',
  avatarUrl: null,
  hasOlder: true,
  hasNewer: true,
  isLoading: false,
  isFetchingOlder: false,
  isFetchingNewer: false,
  loadOlder: vi.fn(),
  loadNewer: vi.fn(),
  goToDate: vi.fn(),
  goToFirst: vi.fn(),
  goToLast: vi.fn(),
  goToRandom: vi.fn(),
  goNewer: vi.fn(),
  goOlder: vi.fn(),
  isLoadingRandom: false,
};

describe('ComicReader', () => {
  beforeEach(() => {
    vi.mocked(useReader).mockReturnValue(mockReader);
    vi.mocked(useReadingList).mockReturnValue({
      comics: [],
      previousComic: null,
      nextComic: null,
      navigateToComic: vi.fn(),
      isLoading: false,
    });
  });

  it('shows a skeleton until the viewport is measured', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: null });

    const { container } = render(<ComicReader comicId={1} />);

    expect(screen.queryByText('Garfield')).not.toBeInTheDocument();
    expect(container.querySelector('[aria-busy="true"]')).toBeInTheDocument();
  });

  it('renders desktop reader on desktop layout', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({
      layout: 'desktop',
    });

    render(<ComicReader comicId={1} />);

    expect(screen.getByText('Garfield')).toBeInTheDocument();
  });

  it('renders mobile reader on mobile layout', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({
      layout: 'mobile',
    });

    render(<ComicReader comicId={1} />);

    expect(screen.getByText('Garfield')).toBeInTheDocument();
  });

  it('keeps the swipe reader on a phone turned sideways, which is tablet width', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: 'tablet' });
    vi.mocked(usePhoneLandscape).mockReturnValueOnce(true);

    render(<ComicReader comicId={1} />);

    expect(useReader).toHaveBeenCalledWith(expect.objectContaining({ mode: 'snap' }));
  });

  it('passes initialDate to useReader', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({
      layout: 'desktop',
    });

    render(<ComicReader comicId={1} initialDate="2026-03-15" />);

    expect(useReader).toHaveBeenCalledWith(
      expect.objectContaining({ comicId: 1, initialDate: '2026-03-15' }),
    );
  });

  it('opens on the latest strip for a future date', () => {
    render(<ComicReader comicId={1} initialDate="9999-01-01" />);

    expect(vi.mocked(useReader).mock.calls.at(-1)![0].initialDate).toBeUndefined();
  });
});
