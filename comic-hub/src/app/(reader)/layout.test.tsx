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

vi.mock('@/contexts/user-context', () => ({
  UserProvider: ({ children, user }: { children: React.ReactNode; user: unknown }) => (
    <div data-testid="user-provider" data-user={JSON.stringify(user)}>
      {children}
    </div>
  ),
}));

vi.mock('@/components/theme/preferences-sync', () => ({
  PreferencesSync: () => <div data-testid="preferences-sync" />,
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

describe('ReaderLayout', () => {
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

  it('renders children wrapped in UserProvider when session exists', async () => {
    const mockUser = createMockUser();
    vi.mocked(getCurrentUser).mockResolvedValue(mockUser);

    const { default: ReaderLayout } = await import('./layout');
    renderInQueryClient(await ReaderLayout({ children: <div>reader content</div> }));

    expect(screen.getByTestId('user-provider')).toBeInTheDocument();
    expect(screen.getByTestId('preferences-sync')).toBeInTheDocument();
    expect(screen.getByText('reader content')).toBeInTheDocument();
  });

  it('redirects to /login with the requested page when session is null', async () => {
    vi.mocked(getCurrentUser).mockResolvedValue(null);
    requestHeaders({ 'x-pathname': '/comics/5/read?date=2026-09-01' });

    const { default: ReaderLayout } = await import('./layout');
    await ReaderLayout({ children: <div>content</div> });

    expect(redirect).toHaveBeenCalledWith('/login?from=%2Fcomics%2F5%2Fread%3Fdate%3D2026-09-01');
  });

  it('redirects to plain /login without a requested path', async () => {
    vi.mocked(getCurrentUser).mockResolvedValue(null);
    requestHeaders();

    const { default: ReaderLayout } = await import('./layout');
    await ReaderLayout({ children: <div>content</div> });

    expect(redirect).toHaveBeenCalledWith('/login');
  });
});
