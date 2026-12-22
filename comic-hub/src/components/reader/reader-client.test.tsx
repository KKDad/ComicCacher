import { render, screen } from '@testing-library/react';
import { useParams } from 'next/navigation';
import { useGetUserPreferencesQuery } from '@/generated/graphql';
import { mockQueryResult } from '@/test/mock-query';
import { mockSearchParams } from '@/test/mock-next';

vi.mock('next/navigation', () => ({
  useParams: vi.fn(),
  useSearchParams: vi.fn(),
}));

vi.mock('@/generated/graphql', () => ({
  useGetUserPreferencesQuery: vi.fn(),
  useGetStripWindowQuery: vi.fn().mockReturnValue({ data: null, isLoading: false }),
  useGetRandomStripQuery: vi.fn().mockReturnValue({ data: null, isLoading: false }),
  useUpdateLastReadMutation: vi.fn().mockReturnValue({ mutate: vi.fn() }),
}));

vi.mock('@/components/reader/comic-reader', () => ({
  ComicReader: ({ comicId, initialDate }: { comicId: number; initialDate?: string }) => (
    <div data-testid="comic-reader" data-comic-id={comicId} data-initial-date={initialDate}>
      ComicReader
    </div>
  ),
}));

vi.mock('@tanstack/react-query', () => ({
  QueryClient: vi.fn(),
  QueryClientProvider: ({ children }: { children: React.ReactNode }) => <>{children}</>,
  useQueryClient: vi.fn().mockReturnValue({
    invalidateQueries: vi.fn(),
  }),
}));

describe('ReaderClient', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.resetModules();
    vi.mocked(useParams).mockReturnValue({ id: '42' });
    mockSearchParams();
  });

  it('renders ComicReader with parsed comicId when prefs loaded', async () => {
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: { preferences: { lastReadDates: [] } },
      isLoading: false,
    }));

    const { ReaderClient } = await import('./reader-client');
    render(<ReaderClient />);

    const reader = screen.getByTestId('comic-reader');
    expect(reader).toBeInTheDocument();
    expect(reader).toHaveAttribute('data-comic-id', '42');
  });

  it('shows loading skeleton when prefs are loading and no date param', async () => {
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: undefined,
      isLoading: true,
    }));

    const { ReaderClient } = await import('./reader-client');
    const { container } = render(<ReaderClient />);

    expect(container.querySelectorAll('[data-slot="skeleton"]').length).toBeGreaterThanOrEqual(1);
  });

  it('uses date param over lastReadDate', async () => {
    mockSearchParams({ date: '2026-03-10' });
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: {
        preferences: {
          lastReadDates: [{ comicId: 42, date: '2026-01-01' }],
        },
      },
      isLoading: false,
    }));

    const { ReaderClient } = await import('./reader-client');
    render(<ReaderClient />);

    const reader = screen.getByTestId('comic-reader');
    expect(reader).toHaveAttribute('data-initial-date', '2026-03-10');
  });

  it('uses lastReadDate when no date param', async () => {
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: {
        preferences: {
          lastReadDates: [{ comicId: 42, date: '2026-02-15' }],
        },
      },
      isLoading: false,
    }));

    const { ReaderClient } = await import('./reader-client');
    render(<ReaderClient />);

    const reader = screen.getByTestId('comic-reader');
    expect(reader).toHaveAttribute('data-initial-date', '2026-02-15');
  });

  it('renders ComicReader even when prefs loading if date param exists', async () => {
    mockSearchParams({ date: '2026-03-10' });
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: undefined,
      isLoading: true,
    }));

    const { ReaderClient } = await import('./reader-client');
    render(<ReaderClient />);

    expect(screen.getByTestId('comic-reader')).toBeInTheDocument();
  });

  it.each(['abc', '2026-02-30', '9999-01-01', ''])('uses lastReadDate over the date param "%s"', async (date) => {
    mockSearchParams({ date });
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: { preferences: { lastReadDates: [{ comicId: 42, date: '2026-02-15' }] } },
      isLoading: false,
    }));

    const { ReaderClient } = await import('./reader-client');
    render(<ReaderClient />);

    expect(screen.getByTestId('comic-reader')).toHaveAttribute('data-initial-date', '2026-02-15');
  });

  it('waits for the preferences when the date param is not a date', async () => {
    mockSearchParams({ date: 'abc' });
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({ data: undefined, isLoading: true }));

    const { ReaderClient } = await import('./reader-client');
    render(<ReaderClient />);

    expect(screen.queryByTestId('comic-reader')).not.toBeInTheDocument();
  });
});
