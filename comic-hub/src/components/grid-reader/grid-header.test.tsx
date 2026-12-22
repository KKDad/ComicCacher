import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { GridHeader } from './grid-header';

const mockGoBack = vi.hoisted(() => vi.fn());
vi.mock('@/lib/navigation-history', () => ({
  useGoBack: (fallback: string) => () => mockGoBack(fallback),
}));

const comics = [{ id: 1, name: 'Garfield' }, { id: 2, name: 'Zits' }];

describe('GridHeader', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('is titled Daily Reader', () => {
    render(<GridHeader comics={comics} onJumpToComic={vi.fn()} />);
    expect(screen.getByRole('heading', { name: 'Daily Reader' })).toBeInTheDocument();
  });

  it('goes back, falling back to the dashboard', async () => {
    render(<GridHeader comics={comics} onJumpToComic={vi.fn()} />);
    await userEvent.click(screen.getByRole('button', { name: 'Go back' }));
    expect(mockGoBack).toHaveBeenCalledWith('/');
  });

  it('jumps to the comic picked from the Comics menu', async () => {
    const onJumpToComic = vi.fn();
    render(<GridHeader comics={comics} onJumpToComic={onJumpToComic} />);

    await userEvent.click(screen.getByRole('button', { name: 'Comics' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Zits' }));

    expect(onJumpToComic).toHaveBeenCalledWith(2);
  });

  it('has nothing to jump to until comics load', () => {
    render(<GridHeader comics={[]} onJumpToComic={vi.fn()} />);
    expect(screen.getByRole('button', { name: 'Comics' })).toBeDisabled();
  });
});
