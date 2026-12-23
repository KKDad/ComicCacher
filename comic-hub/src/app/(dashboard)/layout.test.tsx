import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { getCurrentUser } from '@/lib/auth/session';
import { redirect } from 'next/navigation';
import { cookies, headers } from 'next/headers';
import { useGetUserPreferencesQuery } from '@/generated/graphql';
import { mockCookieStore } from '@/test/mock-cookies';
import { createMockUser, render, screen } from '@/test/test-utils';

vi.mock('@/lib/auth/session', () => ({
  getCurrentUser: vi.fn(),
}));

vi.mock('next/navigation', () => ({
  redirect: vi.fn(),
}));

vi.mock('next/headers', () => ({
  headers: vi.fn(),
  cookies: vi.fn(),
}));

vi.mock('@/components/layout/dashboard-shell', () => ({
  DashboardShell: ({ children }: { children: React.ReactNode }) => (
    <div data-testid="dashboard-shell">{children}</div>
  ),
}));

vi.mock('@/components/theme/preferences-sync', () => ({
  PreferencesSync: () => <div data-testid="preferences-sync" />,
}));

vi.mock('@/contexts/user-context', () => ({
  UserProvider: ({ children, user }: { children: React.ReactNode; user: unknown }) => (
    <div data-testid="user-provider" data-user={JSON.stringify(user)}>
      {children}
    </div>
  ),
}));

// Not renderWithProviders: UserProvider is mocked here, and it would add a second one
function renderInQueryClient(ui: React.ReactElement) {
  const queryClient = new QueryClient();
  render(<QueryClientProvider client={queryClient}>{ui}</QueryClientProvider>);
  return queryClient;
}

function requestHeaders(init: Record<string, string> = {}) {
  vi.mocked(headers).mockResolvedValue(new Headers(init) as Awaited<ReturnType<typeof headers>>);
}

const preferences = { preferences: { favoriteComics: [1] } };

describe('DashboardLayout', () => {
  beforeEach(() => {
    mockCookieStore({ 'comic-hub-jwt': 'test-jwt' });
    vi.spyOn(console, 'log').mockImplementation(() => {});
    vi.spyOn(global, 'fetch').mockImplementation(async () => new Response(JSON.stringify({ data: preferences })));
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.mocked(cookies).mockReset();
    vi.mocked(redirect).mockClear();
  });

  async function renderLayout() {
    const { default: Layout } = await import('./layout');
    const queryClient = renderInQueryClient(await Layout({ children: <div>page content</div> }));
    return queryClient.getQueryData(useGetUserPreferencesQuery.getKey());
  }

  it('hydrates the preferences query', async () => {
    vi.mocked(getCurrentUser).mockResolvedValue(createMockUser());

    expect(await renderLayout()).toEqual(preferences);
  });

  it.each([
    ['the API answers with an error', () => Promise.resolve(new Response('down', { status: 500 }))],
    ['the API is unreachable', () => Promise.reject(new Error('ECONNREFUSED'))],
  ])('renders without hydrating preferences when %s', async (_name, respond) => {
    vi.mocked(getCurrentUser).mockResolvedValue(createMockUser());
    vi.mocked(global.fetch).mockImplementation(respond);

    expect(await renderLayout()).toBeUndefined();
    expect(screen.getByText('page content')).toBeInTheDocument();
    expect(redirect).not.toHaveBeenCalled();
  });

  it('does not ask for preferences without a token', async () => {
    mockCookieStore({});
    vi.mocked(getCurrentUser).mockResolvedValue(null);
    requestHeaders();

    const { default: Layout } = await import('./layout');
    await Layout({ children: <div>content</div> });

    expect(global.fetch).not.toHaveBeenCalled();
    expect(redirect).toHaveBeenCalledWith('/login');
  });

  it('passes session user to UserProvider and renders children', async () => {
    const mockUser = createMockUser();
    vi.mocked(getCurrentUser).mockResolvedValue(mockUser);

    // Dynamic import to get fresh module
    const { default: DashboardLayout } = await import('./layout');
    renderInQueryClient(await DashboardLayout({ children: <div>dashboard content</div> }));

    expect(screen.getByTestId('user-provider')).toBeInTheDocument();
    expect(screen.getByTestId('preferences-sync')).toBeInTheDocument();
    expect(screen.getByTestId('dashboard-shell')).toBeInTheDocument();
    expect(screen.getByText('dashboard content')).toBeInTheDocument();
  });

  it('redirects to /login with the requested page when session returns null', async () => {
    vi.mocked(getCurrentUser).mockResolvedValue(null);
    requestHeaders({ 'x-pathname': '/comics?q=dog' });

    const { default: DashboardLayout } = await import('./layout');
    await DashboardLayout({ children: <div>content</div> });

    expect(redirect).toHaveBeenCalledWith('/login?from=%2Fcomics%3Fq%3Ddog');
  });

  it('redirects to plain /login without a requested path', async () => {
    vi.mocked(getCurrentUser).mockResolvedValue(null);
    requestHeaders();

    const { default: DashboardLayout } = await import('./layout');
    await DashboardLayout({ children: <div>content</div> });

    expect(redirect).toHaveBeenCalledWith('/login');
  });
});
