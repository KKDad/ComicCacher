import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DayOfWeek, DayOutcome, RetrievalStatusEnum } from '@/generated/graphql';
import { comic, days, record } from '@/test/retrieval-health';
import { UserProvider } from '@/contexts/user-context';
import { useRetryStrip } from '@/hooks/use-retry-strip';
import { formatAbsoluteTime } from '@/lib/date-utils';
import { ComicRetrievalDetail, describeComic } from './comic-retrieval-detail';

vi.mock('@/hooks/use-retry-strip', () => ({ useRetryStrip: vi.fn() }));

describe('ComicRetrievalDetail', () => {
  const missing = record('2026-10-08', RetrievalStatusEnum.NetworkError, { httpStatusCode: 403, errorMessage: 'Forbidden' });
  const peanuts = comic(2, 'Peanuts', {
    publicationDays: [DayOfWeek.Monday, DayOfWeek.Friday],
    missingStreak: 1,
    days: days(5, {
      '2026-10-08': { outcome: DayOutcome.Missing, record: missing },
      '2026-10-07': { outcome: DayOutcome.Missing },
      '2026-10-06': { recovered: true, record: record('2026-10-06', RetrievalStatusEnum.RateLimited) },
    }),
  });

  it('shows the schedule and links', () => {
    render(<ComicRetrievalDetail comic={peanuts} />);

    expect(screen.getByText('MON FRI')).toBeInTheDocument();
    expect(screen.getByText('Missing in a row').nextSibling).toHaveTextContent('1');
    expect(screen.getByRole('link', { name: 'Read' })).toHaveAttribute('href', '/comics/2/read');
    expect(screen.getByRole('link', { name: 'Source' })).toHaveAttribute('href', '/sources/gocomics');
  });

  it('lists the days with a record or a gap, newest first, with the full error', () => {
    render(<ComicRetrievalDetail comic={peanuts} />);

    const items = screen.getAllByRole('listitem');
    expect(items).toHaveLength(3);
    expect(items[0]).toHaveTextContent('Oct 8');
    expect(items[0]).toHaveTextContent('HTTP 403');
    expect(items[0]).toHaveTextContent('Forbidden');
    expect(items[1]).toHaveTextContent('missing: not attempted');
    expect(items[2]).toHaveTextContent('recovered after RATE LIMITED');
  });

  it('says when the window has nothing to show', () => {
    render(<ComicRetrievalDetail comic={comic(1, 'Garfield')} />);

    expect(screen.getByText('No attempts or missing strips in the window.')).toBeInTheDocument();
  });

  it('describes the comic', () => {
    expect(describeComic(comic(1, 'A', { indexed: true, active: false, enabled: false }))).toBe(
      'gocomics · numbered strips · inactive · hidden from readers',
    );
    expect(describeComic(comic(1, 'A'))).toBe('gocomics');
  });

  const firstFailed = { status: RetrievalStatusEnum.RateLimited, attemptedAt: '2026-10-06T11:01:00Z' };

  it.each([
    [3, firstFailed, `3 attempts, first failed ${formatAbsoluteTime(firstFailed.attemptedAt)}: RATE LIMITED`],
    [3, { ...firstFailed, attemptedAt: null }, '3 attempts, first failed: RATE LIMITED'],
    [2, null, '2 attempts'],
  ])('says how %i attempts went', (attempts, firstFailure, text) => {
    const day = record('2026-10-08', RetrievalStatusEnum.Success, { attempts, firstFailure });
    render(<ComicRetrievalDetail comic={comic(1, 'Garfield', { days: days(1, { '2026-10-08': { record: day } }) })} />);

    expect(screen.getByText(text)).toBeInTheDocument();
  });

  it.each([1, null])('says nothing about attempts when the count is %s', (attempts) => {
    const day = record('2026-10-08', RetrievalStatusEnum.Success, { attempts, firstFailure: firstFailed });
    render(<ComicRetrievalDetail comic={comic(1, 'Garfield', { days: days(1, { '2026-10-08': { record: day } }) })} />);

    expect(screen.queryByText(/attempts?, first failed|\d attempts?$/)).not.toBeInTheDocument();
  });

  it('lists the six newest days until asked for the rest', async () => {
    const failing = days(9).map((d) => ({ ...d, outcome: DayOutcome.Missing, record: record(d.date, RetrievalStatusEnum.NetworkError) }));
    render(<ComicRetrievalDetail comic={comic(1, 'Garfield', { days: failing })} />);

    expect(screen.getAllByRole('listitem')).toHaveLength(6);
    await userEvent.click(screen.getByRole('button', { name: 'Show all 9' }));
    expect(screen.getAllByRole('listitem')).toHaveLength(9);
  });

  it('cuts a long error to three lines until asked for all of it', async () => {
    const long = 'HTTP error fetching URL https://www.gocomics.com/'.padEnd(400, 'x');
    const day = record('2026-10-08', RetrievalStatusEnum.NetworkError, { errorMessage: long });
    render(<ComicRetrievalDetail comic={comic(1, 'Garfield', { days: days(1, { '2026-10-08': { outcome: DayOutcome.Missing, record: day } }) })} />);

    expect(screen.getByText(long)).toHaveClass('line-clamp-3');
    await userEvent.click(screen.getByRole('button', { name: 'Show full error' }));
    expect(screen.getByText(long)).not.toHaveClass('line-clamp-3');
  });

  it('shows a short error whole, without a toggle', () => {
    render(<ComicRetrievalDetail comic={peanuts} />);

    expect(screen.getByText('Forbidden')).not.toHaveClass('line-clamp-3');
    expect(screen.queryByRole('button', { name: 'Show full error' })).not.toBeInTheDocument();
  });

  describe('retry', () => {
    const retry = vi.fn();

    function renderAs(role: string, shown = peanuts) {
      const user = { username: 'sam', email: 'sam@example.com', displayName: 'Sam', created: '2026-01-01', lastLogin: null, roles: [role] };
      return render(
        <UserProvider user={user}>
          <ComicRetrievalDetail comic={shown} />
        </UserProvider>,
      );
    }

    beforeEach(() => {
      vi.clearAllMocks();
      vi.mocked(useRetryStrip).mockReturnValue({ retry, isRetrying: false });
    });

    it('offers an admin a retry on each missing day only', async () => {
      renderAs('ADMIN');

      expect(screen.getAllByRole('button', { name: /^Retry/ })).toHaveLength(2);
      await userEvent.click(screen.getByRole('button', { name: 'Retry Peanuts for Oct 8' }));

      expect(retry).toHaveBeenCalledWith(2, '2026-10-08');
    });

    it.each([
      ['a non-admin', 'OPERATOR', peanuts],
      ['a numbered source', 'ADMIN', { ...peanuts, indexed: true }],
      ['days on disk', 'ADMIN', comic(1, 'Garfield', { days: days(2, { '2026-10-08': { record: missing } }) })],
    ])('offers no retry for %s', (_, role, shown) => {
      renderAs(role, shown);

      expect(screen.queryByRole('button', { name: /^Retry/ })).not.toBeInTheDocument();
    });

    it.each([
      ['the retry is queued or running', true, false],
      ['its request is in flight', false, true],
    ])('is disabled while %s', (_, retryPending, isRetrying) => {
      vi.mocked(useRetryStrip).mockReturnValue({ retry, isRetrying });

      renderAs('ADMIN', comic(2, 'Peanuts', { days: days(1, { '2026-10-08': { outcome: DayOutcome.Missing, retryPending } }) }));

      const button = screen.getByRole('button', { name: 'Retry Peanuts for Oct 8' });
      expect(button).toBeDisabled();
      expect(button).toHaveTextContent('Retrying…');
    });
  });
});
