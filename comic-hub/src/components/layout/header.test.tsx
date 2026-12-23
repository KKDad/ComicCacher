import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Header } from './header';
import { useLogout } from '@/hooks/use-auth';
import { usePathname } from 'next/navigation';
import { UserProvider } from '@/contexts/user-context';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { createMockUser } from '@/test/test-utils';
import * as gravatar from '@/lib/gravatar';
import { mockRouter, mockSearchParams } from '@/test/mock-next';
import type { User } from '@/types/auth';

vi.mock('@/hooks/use-auth', () => ({
  useLogout: vi.fn(),
}));

vi.mock('@/lib/gravatar', () => ({
  getGravatarUrl: vi.fn(),
}));


function renderHeader(user: User | null = createMockUser()) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <UserProvider user={user}>
        <Header />
      </UserProvider>
    </QueryClientProvider>,
  );
}

describe('Header', () => {
  const mockLogout = vi.fn();

  beforeEach(() => {
    vi.mocked(useLogout).mockReturnValue({ logout: mockLogout, isLoggingOut: false });
    vi.mocked(gravatar.getGravatarUrl).mockResolvedValue(
      'https://www.gravatar.com/avatar/abc123?s=80&d=404',
    );
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('renders the Comics Hub logo', () => {
    renderHeader();
    expect(screen.getByText('Comics')).toBeInTheDocument();
    expect(screen.getByText('Hub')).toBeInTheDocument();
  });

  it('renders search input', () => {
    renderHeader();
    expect(screen.getByPlaceholderText('Search comics...')).toBeInTheDocument();
  });

  it('renders user initials in avatar', () => {
    renderHeader(createMockUser({ displayName: 'John Doe' }));
    expect(screen.getByText('JD')).toBeInTheDocument();
  });

  it('shows "U" fallback when no user', () => {
    renderHeader(null);
    expect(screen.getByText('U')).toBeInTheDocument();
  });

  it('shows user info in dropdown', async () => {
    renderHeader(createMockUser({ displayName: 'Jane Smith', email: 'jane@example.com' }));
    // Click avatar to open dropdown
    const avatar = screen.getByText('JS');
    await userEvent.click(avatar);
    expect(screen.getByText('Jane Smith')).toBeInTheDocument();
    expect(screen.getByText('jane@example.com')).toBeInTheDocument();
  });

  it('has no notification bell or sidebar toggle', () => {
    renderHeader();
    // Only the mobile search toggle and the account menu remain.
    expect(screen.getAllByRole('button')).toHaveLength(2);
    expect(screen.getByRole('button', { name: 'Search comics' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Account menu/ })).toBeInTheDocument();
  });

  it('links the brand to the dashboard instead of using a second h1', () => {
    renderHeader();
    expect(screen.getByRole('link', { name: 'Comics Hub home' })).toHaveAttribute('href', '/');
    expect(screen.queryByRole('heading', { level: 1 })).not.toBeInTheDocument();
  });

  it('offers the operations pages in the account menu to operators', async () => {
    renderHeader(createMockUser({ displayName: 'Op Erator', roles: ['OPERATOR'] }));
    await userEvent.click(screen.getByText('OE'));
    expect(screen.getByRole('menuitem', { name: 'Batch Jobs' })).toHaveAttribute('href', '/batch-jobs');
  });

  it('keeps the operations pages out of the account menu for readers', async () => {
    renderHeader(createMockUser({ displayName: 'Re Ader', roles: ['USER'] }));
    await userEvent.click(screen.getByText('RA'));
    expect(screen.queryByText('Operations')).not.toBeInTheDocument();
  });

  it('computes gravatar URL when user has email', async () => {
    renderHeader(createMockUser({ email: 'avatar@test.com' }));
    // Wait for the async effect to resolve
    await vi.waitFor(() => {
      expect(gravatar.getGravatarUrl).toHaveBeenCalledWith('avatar@test.com');
    });
  });

  it('does not compute gravatar when no email', () => {
    vi.mocked(gravatar.getGravatarUrl).mockClear();
    renderHeader(createMockUser({ email: '' }));
    expect(gravatar.getGravatarUrl).not.toHaveBeenCalled();
  });

  it('falls back when the account has no name or email', async () => {
    vi.mocked(gravatar.getGravatarUrl).mockClear();
    renderHeader(createMockUser({ displayName: null, email: null }));

    await userEvent.click(screen.getByRole('button', { name: 'Account menu for user' }));
    expect(screen.getByText('U')).toBeInTheDocument();
    expect(screen.getAllByText('—')).toHaveLength(2);
    expect(gravatar.getGravatarUrl).not.toHaveBeenCalled();
  });

  it('opens the About dialog from the account menu and returns focus to it', async () => {
    const user = userEvent.setup();
    renderHeader();
    const account = screen.getByRole('button', { name: /Account menu/ });
    await user.click(account);
    await user.click(screen.getByRole('menuitem', { name: 'About Comics Hub' }));
    expect(screen.getByRole('dialog', { name: 'About Comics Hub' })).toBeInTheDocument();

    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    await vi.waitFor(() => expect(account).toHaveFocus());
  });

  it('calls logout when Sign out is clicked', async () => {
    renderHeader();
    // Open dropdown
    const avatar = screen.getByText('TU');
    await userEvent.click(avatar);
    await userEvent.click(screen.getByText('Sign out'));
    expect(mockLogout).toHaveBeenCalledOnce();
  });
});

describe('Header - search', () => {
  const mockPush = vi.fn();
  const mockReplace = vi.fn();
  const mockLogout = vi.fn();

  beforeEach(() => {
    mockPush.mockClear();
    mockReplace.mockClear();
    vi.useFakeTimers({ shouldAdvanceTime: true });
    vi.mocked(useLogout).mockReturnValue({ logout: mockLogout, isLoggingOut: false });
    vi.mocked(gravatar.getGravatarUrl).mockResolvedValue('');
    mockRouter({ push: mockPush, replace: mockReplace });
    vi.mocked(usePathname).mockReturnValue('/comics');
    mockSearchParams();
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('pushes a search URL when arriving from another page', async () => {
    vi.mocked(usePathname).mockReturnValue('/');
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderHeader();
    const input = screen.getAllByPlaceholderText('Search comics...')[0];
    await user.type(input, 'baby');
    vi.advanceTimersByTime(300);
    expect(mockPush).toHaveBeenCalledWith('/comics?q=baby');
  });

  it('replaces the history entry while refining a search on /comics', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderHeader();
    const input = screen.getAllByPlaceholderText('Search comics...')[0];
    await user.type(input, 'baby');
    vi.advanceTimersByTime(300);
    expect(mockReplace).toHaveBeenCalledWith('/comics?q=baby');
    expect(mockPush).not.toHaveBeenCalled();
  });

  it('does not navigate before debounce fires', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderHeader();
    const input = screen.getAllByPlaceholderText('Search comics...')[0];
    await user.type(input, 'ab');
    expect(mockPush).not.toHaveBeenCalledWith(expect.stringContaining('q=ab'));
  });

  it('navigates to /comics when search is cleared', async () => {
    mockSearchParams({ q: 'baby' });
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderHeader();
    await user.click(screen.getByRole('button', { name: 'Clear search' }));
    vi.advanceTimersByTime(300);
    expect(mockReplace).toHaveBeenCalledWith('/comics');
  });

  it('initializes search value from URL on /comics', () => {
    mockSearchParams({ q: 'garfield' });
    renderHeader();
    const input = screen.getAllByPlaceholderText('Search comics...')[0] as HTMLInputElement;
    expect(input.value).toBe('garfield');
  });

  it('clears search value on non-comics pages', () => {
    vi.mocked(usePathname).mockReturnValue('/dashboard');
    renderHeader();
    const input = screen.getAllByPlaceholderText('Search comics...')[0] as HTMLInputElement;
    expect(input.value).toBe('');
  });

  it('does not navigate when value matches current query', () => {
    mockSearchParams({ q: 'test' });
    renderHeader();
    vi.advanceTimersByTime(300);
    expect(mockPush).not.toHaveBeenCalled();
  });

  it('toggles mobile search panel', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderHeader();
    // Mobile search button is the first button in the right section with md:hidden
    const buttons = screen.getAllByRole('button');
    const mobileSearchBtn = buttons.find((b) => b.className.includes('md:hidden'));
    expect(mobileSearchBtn).toBeDefined();
    await user.click(mobileSearchBtn!);
    // Should now have two search inputs (desktop + mobile)
    expect(screen.getAllByPlaceholderText('Search comics...')).toHaveLength(2);
    // Click again to close
    await user.click(mobileSearchBtn!);
    expect(screen.getAllByPlaceholderText('Search comics...')).toHaveLength(1);
  });

  it('clears search and closes mobile panel when mobile clear is clicked', async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderHeader();
    // Open mobile search
    const buttons = screen.getAllByRole('button');
    const mobileSearchBtn = buttons.find((b) => b.className.includes('md:hidden'))!;
    await user.click(mobileSearchBtn);
    // Type in mobile search input
    const inputs = screen.getAllByPlaceholderText('Search comics...');
    const mobileInput = inputs[inputs.length - 1];
    await user.type(mobileInput, 'test');
    // Find and click the clear button in the mobile search panel
    const mobileClearBtns = screen.getAllByRole('button').filter(
      (btn) => btn.getAttribute('type') === 'button'
        && btn.closest('.md\\:hidden.px-4'),
    );
    expect(mobileClearBtns).toHaveLength(1);
    await user.click(mobileClearBtns[0]);
    // Mobile panel should be closed (only 1 search input)
    expect(screen.getAllByPlaceholderText('Search comics...')).toHaveLength(1);
  });

  it('does not navigate to /comics when clearing on non-comics page', async () => {
    vi.mocked(usePathname).mockReturnValue('/dashboard');
    mockSearchParams();
    renderHeader();
    vi.advanceTimersByTime(300);
    expect(mockPush).not.toHaveBeenCalled();
  });
});
