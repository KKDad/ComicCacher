import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useGetRetrievalHealthQuery, DayOutcome, RetrievalStatusEnum, type BatchStatusEnum } from '@/generated/graphql';
import { mockQueryResult } from '@/test/mock-query';
import { mockRouter, mockSearchParams } from '@/test/mock-next';
import { comic, days, health, record, TARGET_DATE } from '@/test/retrieval-health';
import { useResponsiveNav } from '@/hooks/use-responsive-nav';
import RetrievalStatusPage from './page';

vi.mock('@/generated/graphql', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@/generated/graphql')>()),
  useGetRetrievalHealthQuery: vi.fn(),
}));

vi.mock('@/components/batch-jobs/log-viewer', () => ({ LogViewer: () => null }));

vi.mock('@/hooks/use-responsive-nav', () => ({ useResponsiveNav: vi.fn() }));

type Query = ReturnType<typeof useGetRetrievalHealthQuery>;

const missing = record(TARGET_DATE, RetrievalStatusEnum.RateLimited, { httpStatusCode: 429, errorMessage: 'Too many requests' });

const comics = [
  comic(1, 'Garfield'),
  comic(2, 'Peanuts', {
    missingStreak: 1,
    latestError: missing,
    days: days(30, { [TARGET_DATE]: { outcome: DayOutcome.Missing, record: missing } }),
  }),
  comic(3, 'Zits', { source: 'comicskingdom', stale: true, newest: '2026-09-30' }),
  comic(4, 'Retired', { active: false, missingStreak: 0, stale: false }),
  // Older comics have negative ids, taken from the name's hash
  comic(-717937236, 'Drabble'),
];

function givenHealth(extra: Parameters<typeof health>[0] = {}) {
  vi.mocked(useGetRetrievalHealthQuery).mockReturnValue(
    mockQueryResult<Query['data']>({ data: { retrievalHealth: health({ comics, ...extra }) }, isLoading: false, error: null }) as Query,
  );
}

function gridRows() {
  const table = screen.getByRole('table');
  return within(table)
    .getAllByRole('rowheader')
    .map((cell) => within(cell).getByRole('link').textContent);
}

describe('RetrievalStatusPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockSearchParams();
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: 'desktop' });
  });

  function panel() {
    return screen.getByRole('complementary');
  }

  it('shows a skeleton while loading', () => {
    vi.mocked(useGetRetrievalHealthQuery).mockReturnValue(mockQueryResult<Query['data']>({ isLoading: true }) as Query);

    render(<RetrievalStatusPage />);

    expect(screen.queryByText('Retrieval Status')).not.toBeInTheDocument();
  });

  it('shows the error', () => {
    vi.mocked(useGetRetrievalHealthQuery).mockReturnValue(
      mockQueryResult<Query['data']>({ isLoading: false, error: new Error('boom') }) as Query,
    );

    render(<RetrievalStatusPage />);

    expect(screen.getByText('Failed to load retrieval status')).toBeInTheDocument();
    expect(screen.getByText('boom')).toBeInTheDocument();
  });

  it('keeps the loaded page when a background reload fails', () => {
    vi.mocked(useGetRetrievalHealthQuery).mockReturnValue(
      mockQueryResult<Query['data']>({ data: { retrievalHealth: health({ comics }) }, isLoading: false, error: new Error('boom') }) as Query,
    );

    render(<RetrievalStatusPage />);

    expect(screen.queryByText('Failed to load retrieval status')).not.toBeInTheDocument();
    expect(gridRows()).toContain('Garfield');
  });

  it('takes the full width of the page', () => {
    givenHealth();

    const { container } = render(<RetrievalStatusPage />);

    expect(container.querySelector('[data-layout="wide"]')).not.toBeNull();
  });

  it('asks for the 30-day window', () => {
    givenHealth();

    render(<RetrievalStatusPage />);

    expect(useGetRetrievalHealthQuery).toHaveBeenCalledWith({ days: 30 }, expect.anything());
  });

  it.each([
    { status: 'STARTED', retryPending: false, interval: 15_000 },
    { status: 'STARTED', retryPending: true, interval: 3_000 },
    { status: 'COMPLETED', retryPending: true, interval: 3_000 },
    { status: 'COMPLETED', retryPending: false, interval: false },
  ])('reloads every $interval with the last run $status and retryPending=$retryPending', ({ status, retryPending, interval }) => {
    givenHealth();
    render(<RetrievalStatusPage />);
    const options = vi.mocked(useGetRetrievalHealthQuery).mock.lastCall![1]!;
    const refetchInterval = options.refetchInterval as (query: { state: { data?: Query['data'] } }) => number | false;
    const lastRun = { ...health().lastRun!, status: status as BatchStatusEnum };
    const retried = comic(2, 'B', { days: days(3, { [TARGET_DATE]: { outcome: DayOutcome.Missing, retryPending } }) });
    const data = { retrievalHealth: health({ lastRun, comics: [comic(1, 'A'), retried] }) };

    expect(refetchInterval({ state: { data } })).toBe(interval);
    expect(refetchInterval({ state: {} })).toBe(false);
  });

  it('lists every comic by name, inactive ones last', () => {
    givenHealth();

    render(<RetrievalStatusPage />);

    expect(gridRows()).toEqual(['Drabble', 'Garfield', 'Peanuts', 'Zits', 'Retired']);
  });

  it('lists only the comics that need attention, worst first, with attention=1', () => {
    mockSearchParams({ attention: '1' });
    givenHealth();

    render(<RetrievalStatusPage />);

    expect(gridRows()).toEqual(['Peanuts', 'Zits']);
  });

  it('filters by source and name from the URL', () => {
    mockSearchParams({ source: 'gocomics', q: 'pea' });
    givenHealth();

    render(<RetrievalStatusPage />);

    expect(gridRows()).toEqual(['Peanuts']);
  });

  it('shows the window of days from the URL', () => {
    mockSearchParams({ days: '7' });
    givenHealth();

    render(<RetrievalStatusPage />);

    expect(within(screen.getByRole('table')).getAllByRole('columnheader')).toHaveLength(7 + 2);
  });

  it('writes a filter change to the URL', async () => {
    const router = mockRouter();
    givenHealth();

    render(<RetrievalStatusPage />);
    await userEvent.click(screen.getByRole('switch', { name: 'Only comics needing attention' }));

    expect(router.replace).toHaveBeenCalledWith('/?attention=1', { scroll: false });
  });

  it('says so when every comic is up to date', () => {
    mockSearchParams({ attention: '1' });
    givenHealth({ comics: [comic(1, 'Garfield')] });

    render(<RetrievalStatusPage />);

    expect(screen.getByText('Every comic is up to date.')).toBeInTheDocument();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });

  it('shows the worst comic in the panel when none is selected', () => {
    givenHealth();

    render(<RetrievalStatusPage />);

    expect(within(panel()).getByRole('heading', { name: 'Peanuts' })).toBeInTheDocument();
    expect(within(panel()).getByText('Too many requests')).toBeInTheDocument();
    expect(screen.getByRole('rowheader', { name: 'Peanuts' }).closest('tr')).toHaveAttribute('aria-current', 'true');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('shows the comic named in the URL', () => {
    mockSearchParams({ comic: '3' });
    givenHealth();

    render(<RetrievalStatusPage />);

    expect(within(panel()).getByRole('heading', { name: 'Zits' })).toBeInTheDocument();
  });

  it('selects a comic with a negative id', async () => {
    const router = mockRouter();
    mockSearchParams({ comic: '-717937236' });
    givenHealth();

    render(<RetrievalStatusPage />);
    expect(within(panel()).getByRole('heading', { name: 'Drabble' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('img', { name: /Garfield, Oct 8/ }));
    await userEvent.click(screen.getByRole('img', { name: /Drabble, Oct 8/ }));
    expect(router.replace).toHaveBeenLastCalledWith('/?comic=-717937236', { scroll: false });
  });

  it('keeps the panel to the comics the filters list', () => {
    mockSearchParams({ source: 'comicskingdom', comic: '2' });
    givenHealth();

    render(<RetrievalStatusPage />);

    expect(within(panel()).getByRole('heading', { name: 'Zits' })).toBeInTheDocument();
  });

  it('selects a comic in the URL when its row is clicked, without a slide-over', async () => {
    const router = mockRouter();
    givenHealth();

    render(<RetrievalStatusPage />);
    await userEvent.click(screen.getByRole('img', { name: /Garfield, Oct 8/ }));

    expect(router.replace).toHaveBeenCalledWith('/?comic=1', { scroll: false });
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('steps to the next and previous comic with the arrow keys in the grid', async () => {
    const router = mockRouter();
    mockSearchParams({ comic: '2' });
    givenHealth();

    render(<RetrievalStatusPage />);
    screen.getByRole('region', { name: /Results by day/ }).focus();
    await userEvent.keyboard('{ArrowDown}');
    expect(router.replace).toHaveBeenLastCalledWith('/?comic=3', { scroll: false });

    await userEvent.keyboard('{ArrowUp}');
    expect(router.replace).toHaveBeenLastCalledWith('/?comic=1', { scroll: false });
  });

  it('leaves the arrow keys to the page outside the grid', async () => {
    const router = mockRouter();
    givenHealth();

    render(<RetrievalStatusPage />);
    await userEvent.keyboard('{ArrowDown}');

    expect(router.replace).not.toHaveBeenCalled();
  });

  it('keeps every letter typed while the address lags behind', async () => {
    const router = mockRouter();
    givenHealth();
    render(<RetrievalStatusPage />);
    const search = screen.getByRole('searchbox', { name: 'Search comics' });

    // The mocked router never moves the address, as with letters arriving faster than it updates
    await userEvent.type(search, 'zits');

    expect(search).toHaveValue('zits');
    expect(gridRows()).toEqual(['Zits']);
    expect(router.replace).toHaveBeenLastCalledWith('/?q=zits', { scroll: false });
  });

  it('leaves the arrow keys to the search box', async () => {
    const router = mockRouter();
    givenHealth();

    render(<RetrievalStatusPage />);
    await userEvent.click(screen.getByRole('searchbox', { name: 'Search comics' }));
    await userEvent.keyboard('{ArrowDown}');

    expect(router.replace).not.toHaveBeenCalledWith(expect.stringContaining('comic='), expect.anything());
  });

  it('opens a slide-over for the selected comic on phones', async () => {
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: 'mobile' });
    mockSearchParams({ comic: '2' });
    givenHealth();

    render(<RetrievalStatusPage />);

    const drawer = await screen.findByRole('dialog');
    expect(within(drawer).getByText('Peanuts')).toBeInTheDocument();
    expect(within(drawer).getByText('Too many requests')).toBeInTheDocument();
    expect(within(drawer).getByText('HTTP 429')).toBeInTheDocument();
  });

  it('opens no slide-over on phones until a comic is chosen', () => {
    vi.mocked(useResponsiveNav).mockReturnValue({ layout: 'mobile' });
    givenHealth();

    render(<RetrievalStatusPage />);

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('shows the empty state without comics', () => {
    givenHealth({ comics: [] });

    render(<RetrievalStatusPage />);

    expect(screen.getByText('No comics yet')).toBeInTheDocument();
  });
});
