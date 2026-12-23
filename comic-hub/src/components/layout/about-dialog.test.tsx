import { createRef } from 'react';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { toast } from 'sonner';
import { AboutDialog } from './about-dialog';
import { useGetApiBuildInfoQuery, type GetApiBuildInfoQuery } from '@/generated/graphql';
import { mockQueryResult } from '@/test/mock-query';

vi.mock('@/generated/graphql', () => ({ useGetApiBuildInfoQuery: vi.fn() }));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));

const API_BUILD = { version: '2.7.4', buildTime: '2026-12-23T15:09:00Z', gitCommit: '7cb68b68aaaa', gitBranch: 'master' };

function renderDialog(result: { isLoading?: boolean; buildInfo?: GetApiBuildInfoQuery['health']['buildInfo'] }) {
  const data = result.buildInfo ? { health: { buildInfo: result.buildInfo } } : undefined;
  vi.mocked(useGetApiBuildInfoQuery).mockReturnValue(
    result.isLoading ? mockQueryResult({ isLoading: true }) : mockQueryResult({ isLoading: false, data }),
  );
  render(<AboutDialog open onOpenChange={vi.fn()} returnFocusRef={createRef()} />);
}

const section = (name: string) => within(screen.getByRole('region', { name }));

describe('AboutDialog', () => {
  afterEach(() => {
    vi.clearAllMocks();
    vi.restoreAllMocks();
  });

  it('shows both builds', () => {
    renderDialog({ buildInfo: API_BUILD });
    expect(screen.getByRole('dialog', { name: 'About Comics Hub' })).toBeInTheDocument();
    expect(section('Comics Hub').getByText('Local build')).toBeInTheDocument();
    expect(section('API').getByText('2.7.4')).toBeInTheDocument();
    expect(section('API').getByRole('link', { name: '7cb68b6' })).toHaveAttribute(
      'href',
      'https://github.com/KKDad/ComicCacher/commit/7cb68b68aaaa',
    );
    expect(section('API').queryByText('Branch')).not.toBeInTheDocument();
  });

  it('shows the branch of a build that is not from master', () => {
    renderDialog({ buildInfo: { ...API_BUILD, gitBranch: 'feature/x' } });
    expect(section('API').getByText('feature/x')).toBeInTheDocument();
  });

  it('shows its own build while the API answers', () => {
    renderDialog({ isLoading: true });
    expect(section('Comics Hub').getByText('Local build')).toBeInTheDocument();
    expect(screen.getByRole('status', { name: 'Loading API build' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Copy details' })).toBeDisabled();
  });

  it('says so when the API cannot be reached', () => {
    renderDialog({});
    expect(section('API').getByText("Couldn't reach the API.")).toBeInTheDocument();
    expect(section('Comics Hub').getByText('Local build')).toBeInTheDocument();
  });

  it('copies both builds', async () => {
    const user = userEvent.setup();
    renderDialog({ buildInfo: API_BUILD });
    await user.click(screen.getByRole('button', { name: 'Copy details' }));
    expect(await navigator.clipboard.readText()).toContain('API: 2.7.4, built 2026-12-23T15:09:00Z, commit 7cb68b68aaaa');
    expect(toast.success).toHaveBeenCalled();
  });

  it('says so when copying fails', async () => {
    const user = userEvent.setup();
    vi.spyOn(navigator.clipboard, 'writeText').mockRejectedValue(new Error('denied'));
    renderDialog({ buildInfo: API_BUILD });
    await user.click(screen.getByRole('button', { name: 'Copy details' }));
    expect(toast.error).toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
  });
});
