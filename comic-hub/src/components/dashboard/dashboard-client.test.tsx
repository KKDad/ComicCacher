import { act, screen, within } from '@testing-library/react';
import { DashboardClient } from './dashboard-client';
import { useGetUserPreferencesQuery, useAddFavoriteMutation, useRemoveFavoriteMutation } from '@/generated/graphql';
import { usePreferencesStore } from '@/stores/preferences-store';
import { DEFAULT_DISPLAY_SETTINGS } from '@/lib/preferences-defaults';
import { useAllComics } from '@/hooks/use-all-comics';
import { imageSrc, mockComic, renderWithProviders } from '@/test/test-utils';
import { mockMutationResult, mockQueryResult, captureMutation } from '@/test/mock-query';

vi.mock('@/hooks/use-all-comics', () => ({
  useAllComics: vi.fn(),
}));

vi.mock('@/generated/graphql', () => ({
  useGetUserPreferencesQuery: Object.assign(vi.fn(), { getKey: () => ['GetUserPreferences'] }),
  useAddFavoriteMutation: vi.fn(),
  useRemoveFavoriteMutation: vi.fn(),
}));

const mockMutate = vi.fn();
const mockMutation = { mutate: mockMutate, isPending: false };

const mockComics = [
  {
    id: 1,
    name: 'Garfield',
    avatarUrl: 'https://example.com/garfield.png',
    newest: '2024-01-15',
    lastStrip: { date: '2024-01-15', imageUrl: 'https://example.com/strip.png' },
  },
  {
    id: 2,
    name: 'Peanuts',
    avatarUrl: null,
    newest: '2024-01-15',
    lastStrip: null,
  },
];

function mockAllComics(
  comics: Parameters<typeof mockComic>[0][],
  extra: Partial<ReturnType<typeof useAllComics>> = {},
) {
  vi.mocked(useAllComics).mockReturnValue({ comics: comics.map(mockComic), isLoading: false, error: null, ...extra });
}

describe('DashboardClient', () => {
  beforeEach(() => {
    usePreferencesStore.setState({
      settings: DEFAULT_DISPLAY_SETTINGS,
      isHydrated: true,
    });
    mockAllComics(mockComics);
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: {
        preferences: {
          favoriteComics: [1],
          lastReadDates: [{ comicId: 1, date: '2024-01-14' }],
        },
      },
      isLoading: false,
      error: null,
    }));
    vi.mocked(useAddFavoriteMutation).mockReturnValue(mockMutationResult(mockMutation));
    vi.mocked(useRemoveFavoriteMutation).mockReturnValue(mockMutationResult(mockMutation));
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('renders error state when comics query fails', () => {
    mockAllComics([], { error: new Error('Network error') });
    renderWithProviders(<DashboardClient />);
    expect(screen.getByText('Failed to load dashboard')).toBeInTheDocument();
    expect(screen.getByText('Network error')).toBeInTheDocument();
  });

  it('renders error state when prefs query fails', () => {
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: null,
      isLoading: false,
      error: new Error('Prefs error'),
    }));
    renderWithProviders(<DashboardClient />);
    expect(screen.getByText('Failed to load dashboard')).toBeInTheDocument();
  });

  it('renders page header with display name', () => {
    renderWithProviders(<DashboardClient />);
    expect(screen.getByText(/test user/i)).toBeInTheDocument();
  });

  it('renders favorites section with filtered favorites', () => {
    renderWithProviders(<DashboardClient />);
    // Garfield (id: 1) is in favoriteComics
    expect(screen.getByText('Your Favorites')).toBeInTheDocument();
  });

  it('renders continue reading section', () => {
    renderWithProviders(<DashboardClient />);
    expect(screen.getByText('Continue Where You Left Off')).toBeInTheDocument();
  });

  it('renders latest updates section', () => {
    renderWithProviders(<DashboardClient />);
    expect(screen.getByText('Latest Updates')).toBeInTheDocument();
  });

  it('sorts lastReadDates to find most recent', () => {
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: {
        preferences: {
          favoriteComics: [],
          lastReadDates: [
            { comicId: 2, date: '2024-01-10' },
            { comicId: 1, date: '2024-01-14' },
            { comicId: 2, date: '2024-01-12' },
          ],
        },
      },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);
    // Most recent date is comicId 1 (2024-01-14) → Garfield should appear in continue-reading
    expect(screen.getByRole('link', { name: /continue reading garfield/i })).toBeInTheDocument();
    // Garfield appears in both sections; the "Continue Reading" button confirms lastRead was resolved
    expect(screen.queryByText('No recent reading history')).not.toBeInTheDocument();
  });

  it('handles null preferences', () => {
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: { preferences: null },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);
    expect(screen.getByText('No favorite comics yet')).toBeInTheDocument();
    expect(screen.getByText('No recent reading history')).toBeInTheDocument();
  });

  it('handles lastReadDates with no matching comic', () => {
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: {
        preferences: {
          favoriteComics: [],
          lastReadDates: [{ comicId: 999, date: '2024-01-14' }],
        },
      },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);
    expect(screen.getByText('No recent reading history')).toBeInTheDocument();
  });

  it('falls back to "there" without a signed-in user', () => {
    renderWithProviders(<DashboardClient />, { user: null });
    expect(screen.getByText(/there/i)).toBeInTheDocument();
  });

  it('shows prefs error message', () => {
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: null,
      isLoading: false,
      error: new Error('Prefs failed'),
    }));
    renderWithProviders(<DashboardClient />);
    expect(screen.getByText('Prefs failed')).toBeInTheDocument();
  });

  it('maps comic thumbnail from avatarUrl when no lastStrip', () => {
    mockAllComics([
      { id: 2, name: 'Peanuts', avatarUrl: 'https://example.com/peanuts.png', newest: '2024-01-15', lastStrip: null },
    ]);
    const { container } = renderWithProviders(<DashboardClient />);
    expect([...container.querySelectorAll('img')].map(imageSrc)).toContain('https://example.com/peanuts.png');
  });

  it('invokes addFavorite onSuccess callback', () => {
    const mutation = captureMutation(useAddFavoriteMutation, mockMutation);
    renderWithProviders(<DashboardClient />);
    // Calling onSuccess exercises the invalidateQueries branch
    expect(() => mutation.succeed({ addFavorite: { preference: null, errors: [] } }, { comicId: 1 })).not.toThrow();
  });

  it('invokes removeFavorite onSuccess callback', () => {
    const mutation = captureMutation(useRemoveFavoriteMutation, mockMutation);
    renderWithProviders(<DashboardClient />);
    expect(() => mutation.succeed({ removeFavorite: { preference: null, errors: [] } }, { comicId: 1 })).not.toThrow();
  });

  it('handles empty comics data', () => {
    mockAllComics([]);
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: { preferences: { favoriteComics: [], lastReadDates: [] } },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);
    // Should show empty states
    expect(screen.getByText('No new strips yet')).toBeInTheDocument();
  });

  it('hides continue reading when showContinueReading is false', () => {
    usePreferencesStore.setState({
      settings: { ...DEFAULT_DISPLAY_SETTINGS, showContinueReading: false },
      isHydrated: true,
    });
    renderWithProviders(<DashboardClient />);
    expect(screen.queryByText('Continue Where You Left Off')).not.toBeInTheDocument();
  });

  it('hides favorites when showFavorites is false', () => {
    usePreferencesStore.setState({
      settings: { ...DEFAULT_DISPLAY_SETTINGS, showFavorites: false },
      isHydrated: true,
    });
    renderWithProviders(<DashboardClient />);
    expect(screen.queryByText('Your Favorites')).not.toBeInTheDocument();
  });

  it('hides latest updates when showRecentlyAdded is false', () => {
    usePreferencesStore.setState({
      settings: { ...DEFAULT_DISPLAY_SETTINGS, showRecentlyAdded: false },
      isHydrated: true,
    });
    renderWithProviders(<DashboardClient />);
    expect(screen.queryByText('Latest Updates')).not.toBeInTheDocument();
  });

  it('calls removeFavorite when toggling an existing favorite', () => {
    const removeMutate = vi.fn();
    vi.mocked(useRemoveFavoriteMutation).mockReturnValue(mockMutationResult({ mutate: removeMutate, isPending: false }));
    vi.mocked(useAddFavoriteMutation).mockReturnValue(mockMutationResult({ mutate: vi.fn(), isPending: false }));

    renderWithProviders(<DashboardClient />);

    // Garfield (id: 1) is a favorite — clicking its favorite button should call removeFavorite
    screen.getByRole('button', { name: 'Remove Garfield from favorites' }).click();

    expect(removeMutate).toHaveBeenCalledWith({ comicId: 1 });
  });

  it('calls addFavorite when toggling a non-favorite', () => {
    const addMutate = vi.fn();
    vi.mocked(useAddFavoriteMutation).mockReturnValue(mockMutationResult({ mutate: addMutate, isPending: false }));
    vi.mocked(useRemoveFavoriteMutation).mockReturnValue(mockMutationResult({ mutate: vi.fn(), isPending: false }));

    renderWithProviders(<DashboardClient />);

    // Peanuts (id: 2) is not a favorite — clicking its favorite button should call addFavorite
    screen.getByRole('button', { name: 'Add Peanuts to favorites' }).click();

    expect(addMutate).toHaveBeenCalledWith({ comicId: 2 });
  });

  it('finds favorites beyond the first page of comics', () => {
    const many = Array.from({ length: 60 }, (_, i) => ({
      id: i + 1,
      name: `Comic ${String(i + 1).padStart(2, '0')}`,
      avatarUrl: null,
      newest: '2024-01-15',
      lastStrip: null,
    }));
    mockAllComics(many);
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: { preferences: { favoriteComics: [55], lastReadDates: [{ comicId: 58, date: '2024-01-10' }] } },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);
    const favorites = screen.getByText('Your Favorites').closest('section')!;
    expect(within(favorites).getByRole('link', { name: 'Comic 55' })).toHaveAttribute('href', '/comics/55');
    expect(screen.getByRole('link', { name: /continue reading comic 58/i })).toBeInTheDocument();
  });

  it('orders latest updates newest first, then by name (favorites do not jump ahead), capped at 12', () => {
    const comics = [
      { id: 1, name: 'Old', avatarUrl: null, newest: '2024-01-01', lastStrip: null },
      { id: 2, name: 'Zed', avatarUrl: null, newest: '2024-01-15', lastStrip: null },
      { id: 3, name: 'Fav', avatarUrl: null, newest: '2024-01-15', lastStrip: null },
      { id: 4, name: 'Undated', avatarUrl: null, newest: null, lastStrip: null },
      ...Array.from({ length: 12 }, (_, i) => ({
        id: 100 + i, name: `Mid ${i}`, avatarUrl: null, newest: '2024-01-10', lastStrip: null,
      })),
    ];
    mockAllComics(comics);
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: { preferences: { favoriteComics: [2], lastReadDates: [] } },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);
    const section = screen.getByText('Latest Updates').closest('section')!;
    const names = within(section).getAllByRole('heading', { level: 3 }).map((h) => h.textContent);
    expect(names).toHaveLength(12);
    expect(names.slice(0, 2)).toEqual(['Fav', 'Zed']);
    expect(names).not.toContain('Old');
    expect(names).not.toContain('Undated');
  });

  it('continues the furthest-along comic that still has unread strips', () => {
    mockAllComics([
      { id: 1, name: 'Caught Up', avatarUrl: null, newest: '2024-01-15', lastStrip: null },
      { id: 2, name: 'Behind', avatarUrl: null, newest: '2024-01-15', lastStrip: null },
    ]);
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: {
        preferences: {
          favoriteComics: [],
          lastReadDates: [
            { comicId: 1, date: '2024-01-15' },
            { comicId: 2, date: '2024-01-12' },
          ],
        },
      },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);
    expect(screen.getByRole('link', { name: /continue reading behind/i })).toHaveAttribute(
      'href',
      '/comics/2/read?date=2024-01-12',
    );
    expect(screen.getByText('Read up to Jan 12, 2024')).toBeInTheDocument();
  });

  it('lists unread comics first, then caught-up ones, in the continue row', () => {
    mockAllComics([
      { id: 1, name: 'Caught Up', avatarUrl: null, newest: '2024-01-15', lastStrip: null },
      { id: 2, name: 'Behind', avatarUrl: null, newest: '2024-01-15', lastStrip: null },
    ]);
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: {
        preferences: {
          favoriteComics: [],
          lastReadDates: [
            { comicId: 1, date: '2024-01-15' },
            { comicId: 2, date: '2024-01-12' },
          ],
        },
      },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);

    const links = screen.getAllByRole('link', { name: /^continue reading/i });
    expect(links.map((l) => l.getAttribute('aria-label'))).toEqual(['Continue reading Behind', 'Continue reading Caught Up']);
    expect(screen.getByText('All caught up')).toBeInTheDocument();
  });

  it('marks a strip New only when it is newer than where the user left off', () => {
    mockAllComics([
      { id: 1, name: 'Read Before', avatarUrl: null, newest: '2024-01-15', lastStrip: { date: '2024-01-15', imageUrl: null } },
      { id: 2, name: 'Never Read', avatarUrl: null, newest: '2024-01-15', lastStrip: { date: '2024-01-15', imageUrl: null } },
      { id: 3, name: 'Caught Up', avatarUrl: null, newest: '2024-01-15', lastStrip: { date: '2024-01-15', imageUrl: null } },
    ]);
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: {
        preferences: {
          favoriteComics: [],
          lastReadDates: [
            { comicId: 1, date: '2024-01-10' },
            { comicId: 3, date: '2024-01-15' },
          ],
        },
      },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);

    expect(screen.getAllByText('New')).toHaveLength(1);
  });

  it('shows loading skeletons while comics are still paging in', () => {
    mockAllComics([], { isLoading: true });
    renderWithProviders(<DashboardClient />);
    expect(screen.queryByText('No favorite comics yet')).not.toBeInTheDocument();
  });

  it.each([
    ['showContinueReading', 'Continue Where You Left Off'],
    ['showFavorites', 'Your Favorites'],
    ['showRecentlyAdded', 'Latest Updates'],
  ])('takes %s from the preferences until the store is synced, then from the store', (setting, heading) => {
    usePreferencesStore.setState({ settings: DEFAULT_DISPLAY_SETTINGS, isHydrated: false });
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({
      data: { preferences: { displaySettings: { [setting]: false } } },
      isLoading: false,
      error: null,
    }));
    renderWithProviders(<DashboardClient />);
    expect(screen.queryByText(heading)).not.toBeInTheDocument();

    act(() => usePreferencesStore.setState({ settings: DEFAULT_DISPLAY_SETTINGS, isHydrated: true }));
    expect(screen.getByText(heading)).toBeInTheDocument();
  });

  it('keeps the stored settings while the preferences are still loading', () => {
    usePreferencesStore.setState({ settings: { ...DEFAULT_DISPLAY_SETTINGS, showFavorites: false }, isHydrated: false });
    vi.mocked(useGetUserPreferencesQuery).mockReturnValue(mockQueryResult({ data: undefined, isLoading: true, error: null }));
    renderWithProviders(<DashboardClient />);
    expect(screen.queryByText('Your Favorites')).not.toBeInTheDocument();
  });
});
