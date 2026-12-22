import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReaderBar } from './reader-bar';

vi.mock('@/generated/graphql', () => ({
  useGetStripAvailabilityQuery: vi.fn().mockReturnValue({ data: undefined }),
}));

const props = () => ({
  unit: 'strip' as const,
  date: '2020-03-15',
  oldest: '2020-01-01',
  newest: '2020-03-20',
  canPrevious: true,
  canNext: true,
  onPrevious: vi.fn(),
  onNext: vi.fn(),
  onFirst: vi.fn(),
  onRandom: vi.fn(),
  onLatest: vi.fn(),
  onSelectDate: vi.fn(),
  isLoadingRandom: false,
});

const openMenu = () => userEvent.click(screen.getByRole('button', { name: /^More/ }));

describe('ReaderBar', () => {
  it('steps with Previous and Next', async () => {
    const p = props();
    render(<ReaderBar {...p} />);

    await userEvent.click(screen.getByRole('button', { name: 'Previous strip' }));
    await userEvent.click(screen.getByRole('button', { name: 'Next strip' }));

    expect(p.onPrevious).toHaveBeenCalledOnce();
    expect(p.onNext).toHaveBeenCalledOnce();
  });

  it('disables the step that has nowhere to go', () => {
    render(<ReaderBar {...props()} canPrevious={false} canNext={false} />);

    expect(screen.getByRole('button', { name: 'Previous strip' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Next strip' })).toBeDisabled();
  });

  it.each([
    ['First day', 'onFirst'],
    ['Random day', 'onRandom'],
    ['Latest day', 'onLatest'],
  ] as const)('runs %s from the More menu', async (name, handler) => {
    const p = props();
    render(<ReaderBar {...p} unit="day" />);

    await openMenu();
    await userEvent.click(screen.getByRole('menuitem', { name }));

    expect(p[handler]).toHaveBeenCalledOnce();
  });

  it('shows words beside the arrows, but only icons when compact', () => {
    const { rerender } = render(<ReaderBar {...props()} />);
    expect(screen.getByRole('button', { name: 'Previous strip' })).toHaveTextContent('Previous');

    rerender(<ReaderBar {...props()} compact />);
    expect(screen.getByRole('button', { name: 'Previous strip' })).toHaveTextContent('');
    expect(screen.getByRole('button', { name: 'Next strip' })).toHaveTextContent('');
  });

  it('shows shortcut hints in the menu when given them', async () => {
    render(<ReaderBar {...props()} shortcuts={{ first: 'Home', random: 'R', latest: 'End' }} />);

    await openMenu();

    expect(screen.getByRole('menuitem', { name: 'Random strip' })).toHaveTextContent('R');
    expect(screen.getByRole('menuitem', { name: 'Random strip' })).toHaveAttribute('aria-keyshortcuts', 'R');
  });

  it('holds Random while one is loading', async () => {
    render(<ReaderBar {...props()} isLoadingRandom />);

    await openMenu();

    expect(screen.getByRole('menuitem', { name: 'Random strip' })).toHaveAttribute('aria-disabled', 'true');
  });
});
