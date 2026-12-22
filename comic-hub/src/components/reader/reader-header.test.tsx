import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReaderHeader } from './reader-header';
import { useRouter } from 'next/navigation';

const mockBack = vi.fn();
const mockGoBack = vi.hoisted(() => vi.fn());
vi.mock('@/lib/navigation-history', () => ({
  useGoBack: (fallback: string) => () => mockGoBack(fallback),
}));

describe('ReaderHeader', () => {
  const defaultProps = { comicName: 'Garfield' };

  beforeEach(() => {
    vi.mocked(useRouter).mockReturnValue({
      push: vi.fn(),
      replace: vi.fn(),
      prefetch: vi.fn(),
      back: mockBack,
      refresh: vi.fn(),
      forward: vi.fn(),
      bfcacheId: 'test-bfcache-id',
    });
    vi.clearAllMocks();
  });

  it('renders comic name', () => {
    render(<ReaderHeader {...defaultProps} />);

    expect(screen.getByText('Garfield')).toBeInTheDocument();
  });

  it('renders back button', () => {
    render(<ReaderHeader {...defaultProps} />);

    expect(screen.getByRole('button', { name: /go back/i })).toBeInTheDocument();
  });

  it('goes back, falling back to the comics list, when back button clicked', async () => {
    render(<ReaderHeader {...defaultProps} />);

    await userEvent.click(screen.getByRole('button', { name: /go back/i }));
    expect(mockGoBack).toHaveBeenCalledWith('/comics');
  });

  it('shows a favorite button when given', () => {
    render(<ReaderHeader {...defaultProps} favoriteButton={<button type="button">fav</button>} />);

    expect(screen.getByRole('button', { name: 'fav' })).toBeInTheDocument();
  });

  it('offers fullscreen only when there is a strip to show', async () => {
    const onFullscreen = vi.fn();
    const { rerender } = render(<ReaderHeader {...defaultProps} />);
    expect(screen.queryByRole('button', { name: 'Fullscreen' })).not.toBeInTheDocument();

    rerender(<ReaderHeader {...defaultProps} onFullscreen={onFullscreen} />);
    await userEvent.click(screen.getByRole('button', { name: 'Fullscreen' }));
    expect(onFullscreen).toHaveBeenCalledOnce();
  });

  it('has fixed header with z-sticky', () => {
    const { container } = render(<ReaderHeader {...defaultProps} />);

    const header = container.querySelector('header');
    expect(header?.className).toContain('z-sticky');
    expect(header?.className).toContain('fixed');
  });
});
