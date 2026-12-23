import { render, screen, fireEvent } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DesktopDailyReader } from './desktop-daily-reader';
import { MobileDailyReader } from './mobile-daily-reader';
import { useSwipe } from '@/hooks/use-swipe';
import type { DailyComic, useDailyReader } from '@/hooks/use-daily-reader';

const virtual = vi.hoisted(() => ({ scrollToIndex: vi.fn() }));
vi.mock('@tanstack/react-virtual', () => ({
  useVirtualizer: ({ count }: { count: number }) => ({
    scrollToIndex: virtual.scrollToIndex,
    getTotalSize: () => count * 300,
    getVirtualItems: () => Array.from({ length: count }, (_, index) => ({ index, start: index * 300 })),
    measureElement: vi.fn(),
  }),
}));

vi.mock('@/contexts/user-context', () => ({ useUser: vi.fn().mockReturnValue(null) }));
vi.mock('@/lib/navigation-history', () => ({ useGoBack: () => mockGoBack }));
vi.mock('@/hooks/use-swipe', () => ({ useSwipe: vi.fn().mockReturnValue({}) }));
vi.mock('@/generated/graphql', () => ({
  useGetStripAvailabilityQuery: vi.fn().mockReturnValue({ data: undefined }),
}));

const mockGoBack = vi.hoisted(() => vi.fn());

function comic(id: number, name: string, available = true): DailyComic {
  return {
    id,
    name,
    avatarUrl: null,
    oldest: '2020-01-01',
    newest: '2026-03-29',
    strip: {
      date: '2026-03-29',
      available,
      imageUrl: available ? `/strip/${id}` : null,
      width: 900,
      height: 300,
      transcript: null,
      altText: null, extraImages: [],
    },
  };
}

function createReader(): ReturnType<typeof useDailyReader> {
  return {
    date: '2026-03-28',
    comics: [comic(1, 'Garfield'), comic(2, 'Missing', false), comic(3, 'Zits')],
    isLoading: false,
    oldest: '2020-01-01',
    today: '2026-03-29',
    canGoPrevious: true,
    canGoNext: true,
    goToDate: vi.fn(),
    goToNextDate: vi.fn(),
    goToPreviousDate: vi.fn(),
    goToToday: vi.fn(),
    goToOldest: vi.fn(),
    goToRandomOfComic: vi.fn(),
    goToRandom: vi.fn(),
    isLoadingRandom: false,
  };
}

describe.each([
  ['desktop', DesktopDailyReader],
  ['phone', MobileDailyReader],
])('the %s Daily Reader', (_, Reader) => {
  beforeEach(() => {
    vi.clearAllMocks();
    Element.prototype.scrollTo = vi.fn();
    Element.prototype.scrollIntoView = vi.fn();
  });

  it('steps the full-screen view over a comic with no strip that day', async () => {
    render(<Reader reader={createReader()} />);

    await userEvent.click(screen.getByRole('button', { name: 'View Garfield fullscreen' }));
    await userEvent.click(screen.getByRole('button', { name: 'Next strip' }));

    expect(screen.getByRole('dialog')).toHaveTextContent('Zits');
    expect(screen.queryByRole('button', { name: 'Next strip' })).not.toBeInTheDocument();
  });

  it('steps by days from the bar', async () => {
    const reader = createReader();
    render(<Reader reader={reader} />);

    await userEvent.click(screen.getByRole('button', { name: 'Previous day' }));
    await userEvent.click(screen.getByRole('button', { name: 'Next day' }));

    expect(reader.goToPreviousDate).toHaveBeenCalledOnce();
    expect(reader.goToNextDate).toHaveBeenCalledOnce();
  });
});

describe('Daily Reader on the desktop', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    Element.prototype.scrollTo = vi.fn();
  });

  it.each([
    ['ArrowLeft', 'goToPreviousDate'],
    ['ArrowRight', 'goToNextDate'],
    ['Home', 'goToOldest'],
    ['End', 'goToToday'],
    ['r', 'goToRandom'],
  ] as const)('answers %s with %s', (key, action) => {
    const reader = createReader();
    render(<DesktopDailyReader reader={reader} />);

    fireEvent.keyDown(window, { key });

    expect(reader[action]).toHaveBeenCalledOnce();
  });

  it('leaves the date alone while the full-screen view is open', async () => {
    const reader = createReader();
    render(<DesktopDailyReader reader={reader} />);
    await userEvent.click(screen.getByRole('button', { name: 'View Garfield fullscreen' }));

    for (const key of ['Home', 'End', 'r']) fireEvent.keyDown(window, { key });

    expect(reader.goToOldest).not.toHaveBeenCalled();
    expect(reader.goToToday).not.toHaveBeenCalled();
    expect(reader.goToRandom).not.toHaveBeenCalled();
  });

  it('goes back on Escape', () => {
    render(<DesktopDailyReader reader={createReader()} />);
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(mockGoBack).toHaveBeenCalledOnce();
  });

  it('scrolls to the comic picked from the Comics menu', async () => {
    render(<DesktopDailyReader reader={createReader()} />);

    await userEvent.click(screen.getByRole('button', { name: 'Comics' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Zits' }));

    expect(virtual.scrollToIndex).toHaveBeenCalledWith(2, { align: 'start' });
  });
});

describe('Daily Reader on a phone', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    Element.prototype.scrollIntoView = vi.fn();
  });

  it('goes back a day on a swipe right and forward on a swipe left', () => {
    const reader = createReader();
    render(<MobileDailyReader reader={reader} />);
    const swipes = vi.mocked(useSwipe).mock.calls[0][0];

    swipes.onSwipeRight!();
    expect(reader.goToPreviousDate).toHaveBeenCalledOnce();
    swipes.onSwipeLeft!();
    expect(reader.goToNextDate).toHaveBeenCalledOnce();
  });

  it('scrolls to the comic picked from the Comics menu', async () => {
    render(<MobileDailyReader reader={createReader()} />);

    await userEvent.click(screen.getByRole('button', { name: 'Comics' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Zits' }));

    expect(Element.prototype.scrollIntoView).toHaveBeenCalledWith({ block: 'start' });
  });
});
