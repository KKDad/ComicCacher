import { fireEvent, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { LogViewer } from './log-viewer';
import { renderWithProviders } from '@/test/test-utils';
import { useGetBatchJobLogQuery } from '@/generated/graphql';
import { mockQueryResult } from '@/test/mock-query';

vi.mock('@/generated/graphql', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/generated/graphql')>();
  return {
    ...actual,
    useGetBatchJobLogQuery: vi.fn(),
  };
});

describe('LogViewer', () => {
  const defaultProps = {
    open: true,
    onOpenChange: vi.fn(),
    executionId: 42,
    jobName: 'ComicDownloadJob',
    jobLabel: 'Comic Download',
    running: false,
  };

  function mockLog(batchJobLog: string | null, refetch = vi.fn()) {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({ data: { batchJobLog }, isLoading: false, refetch }));
  }

  /** jsdom has no layout, so give the log block its sizes */
  function sizeLog(scrollHeight: number, clientHeight: number) {
    const pre = document.querySelector('pre')!;
    Object.defineProperty(pre, 'scrollHeight', { configurable: true, value: scrollHeight });
    Object.defineProperty(pre, 'clientHeight', { configurable: true, value: clientHeight });
    return pre;
  }

  it('renders title with job label and execution ID', () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({ data: undefined, isLoading: false }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    expect(screen.getByText('Comic Download - Execution #42')).toBeInTheDocument();
  });

  it('shows loading skeletons while fetching', () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({ data: undefined, isLoading: true }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    expect(screen.queryByText('No logs available for this execution')).not.toBeInTheDocument();
  });

  it('shows empty state when no logs available', () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({ data: { batchJobLog: null }, isLoading: false }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    expect(screen.getByText('No logs available for this execution')).toBeInTheDocument();
  });

  it('renders log content in pre-formatted block', () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'INFO Starting job...\nINFO Job completed.' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    expect(screen.getByText(/INFO Starting job/)).toBeInTheDocument();
    expect(screen.getByText(/INFO Job completed/)).toBeInTheDocument();
  });

  it('only fetches when open', () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({ data: undefined, isLoading: false }));
    renderWithProviders(<LogViewer {...defaultProps} open={false} />);
    expect(useGetBatchJobLogQuery).toHaveBeenCalledWith(
      { executionId: 42, jobName: 'ComicDownloadJob' },
      { enabled: false, staleTime: 0, refetchInterval: false },
    );
  });

  it.each([
    { running: true, search: '', refetchInterval: 3000 },
    { running: true, search: 'INFO', refetchInterval: false },
    { running: false, search: '', refetchInterval: false },
  ])('polls every $refetchInterval when running=$running and searching for "$search"', async ({ running, search, refetchInterval }) => {
    mockLog('INFO line');
    renderWithProviders(<LogViewer {...defaultProps} running={running} />);
    if (search) {
      await userEvent.type(screen.getByLabelText('Search logs'), search);
    }

    expect(useGetBatchJobLogQuery).toHaveBeenLastCalledWith(
      { executionId: 42, jobName: 'ComicDownloadJob' },
      { enabled: true, staleTime: 0, refetchInterval },
    );
  });

  it('fetches once more when the run finishes', () => {
    const refetch = vi.fn();
    mockLog('INFO line', refetch);
    const { rerender } = renderWithProviders(<LogViewer {...defaultProps} running />);
    expect(refetch).not.toHaveBeenCalled();

    rerender(<LogViewer {...defaultProps} running={false} />);
    rerender(<LogViewer {...defaultProps} running={false} />);

    expect(refetch).toHaveBeenCalledTimes(1);
  });

  it('does not refetch a finished log', () => {
    const refetch = vi.fn();
    mockLog('INFO line', refetch);
    const { rerender, unmount } = renderWithProviders(<LogViewer {...defaultProps} />);
    rerender(<LogViewer {...defaultProps} />);
    unmount();

    expect(refetch).not.toHaveBeenCalled();
  });

  it('follows the tail of a running log until the user scrolls up', () => {
    mockLog('line 1');
    const { rerender } = renderWithProviders(<LogViewer {...defaultProps} running />);
    const pre = sizeLog(1000, 200);
    const update = (content: string, running = true) => {
      mockLog(content);
      rerender(<LogViewer {...defaultProps} running={running} />);
    };

    update('line 1\nline 2');
    expect(pre.scrollTop).toBe(1000);

    pre.scrollTop = 300;
    fireEvent.scroll(pre);
    update('line 1\nline 2\nline 3');
    expect(pre.scrollTop).toBe(300);

    // Back within reach of the bottom: following again, including the final fetch after the run ends
    pre.scrollTop = 780;
    fireEvent.scroll(pre);
    update('line 1\nline 2\nline 3\nline 4', false);
    expect(pre.scrollTop).toBe(1000);
  });

  it('leaves a finished log at the top', () => {
    mockLog('line 1');
    const { rerender } = renderWithProviders(<LogViewer {...defaultProps} />);
    const pre = sizeLog(1000, 200);

    mockLog('line 1\nline 2');
    rerender(<LogViewer {...defaultProps} />);

    expect(pre.scrollTop).toBe(0);
  });

  it('marks a running log, and says updates pause while searching', async () => {
    mockLog('INFO line');
    renderWithProviders(<LogViewer {...defaultProps} running />);
    expect(screen.getByText('Running…')).toBeInTheDocument();

    await userEvent.type(screen.getByLabelText('Search logs'), 'INFO');

    expect(screen.getByText('Running… (updates paused while searching)')).toBeInTheDocument();
  });

  it('has no running marker on a finished log', () => {
    mockLog('INFO line');
    renderWithProviders(<LogViewer {...defaultProps} />);
    expect(screen.queryByText(/Running…/)).not.toBeInTheDocument();
  });

  it('waits for output while a running job has written nothing', () => {
    mockLog(null);
    renderWithProviders(<LogViewer {...defaultProps} running />);
    expect(screen.getByText('Waiting for log output…')).toBeInTheDocument();
    expect(screen.queryByText('No logs available for this execution')).not.toBeInTheDocument();
  });

  it('shows search bar when log content is present', () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'some log content' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    expect(screen.getByLabelText('Search logs')).toBeInTheDocument();
  });

  it('does not show search bar when no log content', () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({ data: { batchJobLog: null }, isLoading: false }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    expect(screen.queryByLabelText('Search logs')).not.toBeInTheDocument();
  });

  it('highlights matches and shows match count', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'ERROR first\nINFO second\nERROR third' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    await userEvent.type(screen.getByLabelText('Search logs'), 'ERROR');

    const marks = screen.getAllByText('ERROR');
    expect(marks).toHaveLength(2);
    expect(marks[0].tagName).toBe('MARK');
    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 2');
  });

  it('shows 0 results for non-matching search', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'INFO some log line' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    await userEvent.type(screen.getByLabelText('Search logs'), 'NOTFOUND');

    expect(screen.getByTestId('match-count')).toHaveTextContent('0 results');
  });

  it('navigates to next match when Next button is clicked', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'ERROR first\nERROR second\nERROR third' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    await userEvent.type(screen.getByLabelText('Search logs'), 'ERROR');

    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 3');

    await userEvent.click(screen.getByLabelText('Next match'));
    expect(screen.getByTestId('match-count')).toHaveTextContent('2 of 3');

    await userEvent.click(screen.getByLabelText('Next match'));
    expect(screen.getByTestId('match-count')).toHaveTextContent('3 of 3');

    // Wraps around
    await userEvent.click(screen.getByLabelText('Next match'));
    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 3');
  });

  it('navigates to previous match when Prev button is clicked', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'ERROR first\nERROR second' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    await userEvent.type(screen.getByLabelText('Search logs'), 'ERROR');

    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 2');

    // Wraps to last
    await userEvent.click(screen.getByLabelText('Previous match'));
    expect(screen.getByTestId('match-count')).toHaveTextContent('2 of 2');
  });

  it('disables prev/next buttons when no matches', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'INFO nothing here' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    await userEvent.type(screen.getByLabelText('Search logs'), 'MISSING');

    expect(screen.getByLabelText('Previous match')).toBeDisabled();
    expect(screen.getByLabelText('Next match')).toBeDisabled();
  });

  it('focuses search input on Ctrl+F keydown', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'INFO some log content' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    const searchInput = screen.getByLabelText('Search logs');
    const dialog = screen.getByRole('dialog');

    await userEvent.click(dialog);
    await userEvent.keyboard('{Control>}f{/Control}');

    expect(document.activeElement).toBe(searchInput);
  });

  it('navigates to next match on Enter in search input', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'ERROR first\nERROR second\nERROR third' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    const searchInput = screen.getByLabelText('Search logs');
    await userEvent.type(searchInput, 'ERROR');
    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 3');

    await userEvent.keyboard('{Enter}');
    expect(screen.getByTestId('match-count')).toHaveTextContent('2 of 3');
  });

  it('navigates to previous match on Shift+Enter in search input', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'ERROR first\nERROR second' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    const searchInput = screen.getByLabelText('Search logs');
    await userEvent.type(searchInput, 'ERROR');
    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 2');

    await userEvent.keyboard('{Shift>}{Enter}{/Shift}');
    expect(screen.getByTestId('match-count')).toHaveTextContent('2 of 2');
  });

  it('does not navigate on Enter that confirms an IME composition', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'ERROR first\nERROR second' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    const searchInput = screen.getByLabelText('Search logs');
    await userEvent.type(searchInput, 'ERROR');
    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 2');

    fireEvent.keyDown(searchInput, { key: 'Enter', isComposing: true });
    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 2');

    // Safari can clear isComposing before the confirming keydown; keyCode 229 still marks it
    fireEvent.keyDown(searchInput, { key: 'Enter', keyCode: 229 });
    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 2');
  });

  it('performs case-insensitive search', async () => {
    vi.mocked(useGetBatchJobLogQuery).mockReturnValue(mockQueryResult({
      data: { batchJobLog: 'Error first\nerror second\nERROR third' },
      isLoading: false,
    }));
    renderWithProviders(<LogViewer {...defaultProps} />);
    await userEvent.type(screen.getByLabelText('Search logs'), 'error');

    expect(screen.getByTestId('match-count')).toHaveTextContent('1 of 3');
  });
});
