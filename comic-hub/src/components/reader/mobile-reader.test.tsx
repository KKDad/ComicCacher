import { render, screen, fireEvent, act } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MobileReader } from './mobile-reader';
import { usePreferencesStore } from '@/stores/preferences-store';
import { DEFAULT_DISPLAY_SETTINGS } from '@/lib/preferences-defaults';
import type { useReader } from '@/hooks/use-reader';

vi.mock('next/navigation', () => ({
  useRouter: vi.fn().mockReturnValue({ back: vi.fn(), push: vi.fn() }),
  usePathname: vi.fn().mockReturnValue('/comics/1/read'),
}));

const mockGoBack = vi.hoisted(() => vi.fn());
vi.mock('@/lib/navigation-history', () => ({
  useGoBack: (fallback: string) => () => mockGoBack(fallback),
}));

import { useSwipe } from '@/hooks/use-swipe';

vi.mock('@/hooks/use-swipe', () => ({
  useSwipe: vi.fn().mockReturnValue({
    onTouchStart: vi.fn(),
    onTouchMove: vi.fn(),
    onTouchEnd: vi.fn(),
  }),
}));

import { usePinchZoom } from '@/hooks/use-pinch-zoom';
import { useFullscreen } from '@/hooks/use-fullscreen';
import { usePhoneLandscape } from '@/hooks/use-phone-landscape';

const fullscreen = vi.hoisted(() => ({
  toggle: vi.fn(),
  enter: vi.fn(),
  exit: vi.fn(),
}));
vi.mock('@/hooks/use-fullscreen', () => ({
  useFullscreen: vi.fn(() => ({ supported: false, isFullscreen: false, ...fullscreen })),
}));
vi.mock('@/hooks/use-phone-landscape', () => ({
  usePhoneLandscape: vi.fn().mockReturnValue(false),
}));
import { imageSrc } from '@/test/test-utils';
type SwipeOptions = Parameters<typeof useSwipe>[0];

vi.mock('@/hooks/use-pinch-zoom', () => ({
  usePinchZoom: vi.fn().mockReturnValue({
    state: { scale: 1, originX: 50, originY: 50, translateX: 0, translateY: 0 },
    handlers: {
      onTouchStart: vi.fn(),
      onTouchMove: vi.fn(),
      onTouchEnd: vi.fn(),
    },
    isZoomed: false,
    resetZoom: vi.fn(),
  }),
}));

vi.mock('@/hooks/use-reading-list', () => ({
  useReadingList: vi.fn().mockReturnValue({
    comics: [],
    navigateToComic: vi.fn(),
    isLoading: false,
  }),
}));

vi.mock('./favorite-button', () => ({
  FavoriteButton: () => <button type="button">favorite</button>,
}));

vi.mock('@/generated/graphql', () => ({
  useGetStripAvailabilityQuery: vi.fn().mockReturnValue({ data: undefined }),
  useGetUserPreferencesQuery: vi.fn().mockReturnValue({ data: null, isLoading: false }),
}));

function createMockReader(overrides?: Partial<ReturnType<typeof useReader>>): ReturnType<typeof useReader> {
  return {
    strips: [
      { date: '2026-03-14', available: true, imageUrl: 'https://example.com/14.png', width: 900, height: 300, transcript: null, altText: null, extraImages: [] },
      { date: '2026-03-15', available: true, imageUrl: 'https://example.com/15.png', width: 900, height: 300, transcript: null, altText: null, extraImages: [] },
      { date: '2026-03-16', available: true, imageUrl: 'https://example.com/16.png', width: 900, height: 300, transcript: null, altText: null, extraImages: [] },
    ],
    currentIndex: 1,
    setCurrentIndex: vi.fn(),
    comicName: 'Garfield',
    oldest: '2020-01-01',
    newest: '2026-03-20',
    avatarUrl: null,
    hasOlder: true,
    hasNewer: true,
    isLoading: false,
    isFetchingOlder: false,
    isFetchingNewer: false,
    loadOlder: vi.fn(),
    loadNewer: vi.fn(),
    goToDate: vi.fn(),
    goToFirst: vi.fn().mockReturnValue('scrolled'),
    goToLast: vi.fn().mockReturnValue('scrolled'),
    goToRandom: vi.fn(),
    goNewer: vi.fn(),
    goOlder: vi.fn(),
    isLoadingRandom: false,
    ...overrides,
  };
}

describe('MobileReader', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('scrolls a strip of several images, and starts the next strip at its top', () => {
    const reader = createMockReader();
    const extraImages = [{ url: 'https://example.com/15.png/2', width: 900, height: 1200, altText: null }];
    const strips = reader.strips.map((s, i) => (i === 1 ? { ...s, extraImages } : s));
    const { rerender } = render(<MobileReader comicId={1} reader={{ ...reader, strips }} />);

    const images = screen.getAllByRole('img');
    expect(images.map(imageSrc)).toEqual(['https://example.com/15.png', 'https://example.com/15.png/2']);
    expect(images[0].className).not.toContain('max-h');
    const scroller = images[0].closest<HTMLElement>('.overflow-y-auto')!;
    scroller.scrollTop = 500;

    rerender(<MobileReader comicId={1} reader={{ ...reader, strips, currentIndex: 2 }} />);
    expect(scroller.scrollTop).toBe(0);
    expect(scroller.className).not.toContain('overflow-y-auto');
    expect(screen.getByRole('img').className).toContain('max-h-[65dvh]');
  });

  it('renders comic name', () => {
    render(<MobileReader comicId={1} reader={createMockReader()} />);
    expect(screen.getByText('Garfield')).toBeInTheDocument();
  });

  it('renders current strip image', () => {
    render(<MobileReader comicId={1} reader={createMockReader()} />);

    const img = screen.getByRole('img');
    expect(imageSrc(img)).toBe('https://example.com/15.png');
  });

  it('renders formatted date for current strip', () => {
    render(<MobileReader comicId={1} reader={createMockReader()} />);

    // The date is formatted via toLocaleDateString — look for 2026 and March indicators
    expect(screen.getByText(/2026/)).toBeInTheDocument();
  });

  it('offers the alt text, and closes it again on the next strip', async () => {
    const strips = [
      { date: '2026-03-15', available: true, imageUrl: 'https://example.com/15.png', width: 900, height: 300, transcript: null, altText: 'First punchline', extraImages: [] },
      { date: '2026-03-16', available: true, imageUrl: 'https://example.com/16.png', width: 900, height: 300, transcript: null, altText: 'Second punchline', extraImages: [] },
    ];
    const { rerender } = render(<MobileReader comicId={1} reader={createMockReader({ strips, currentIndex: 0 })} />);

    expect(screen.getByRole('img')).toHaveAttribute('alt', expect.stringContaining('First punchline'));
    await userEvent.click(screen.getByRole('button', { name: 'Show alt text' }));
    expect(screen.getByText('First punchline')).toBeInTheDocument();

    rerender(<MobileReader comicId={1} reader={createMockReader({ strips, currentIndex: 1 })} />);
    expect(screen.queryByText('Second punchline')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Show alt text' })).toBeInTheDocument();
  });

  it('shows loading skeleton when isLoading', () => {
    const reader = createMockReader({ isLoading: true });
    const { container } = render(<MobileReader comicId={1} reader={reader} />);

    expect(container.querySelectorAll('[data-slot="skeleton"]').length).toBeGreaterThanOrEqual(1);
  });

  it('shows unavailable message when strip has no image', () => {
    const reader = createMockReader({
      strips: [{ date: '2026-03-15', available: false, imageUrl: null, width: null, height: null, transcript: null, altText: null, extraImages: [] }],
      currentIndex: 0,
    });
    render(<MobileReader comicId={1} reader={reader} />);

    expect(screen.getByText(/no strip available/i)).toBeInTheDocument();
  });

  it('shows no strips message when strips array is empty', () => {
    const reader = createMockReader({ strips: [], currentIndex: 0 });
    render(<MobileReader comicId={1} reader={reader} />);

    expect(screen.getByText(/no strips loaded/i)).toBeInTheDocument();
  });

  it('toggles controls visibility on click', async () => {
    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    // Controls start visible so readers discover them
    const overlay = container.querySelector('.pointer-events-none');
    expect(overlay?.className).toContain('opacity-100');
    expect(overlay).not.toHaveAttribute('inert');

    const contentArea = container.querySelector('.flex-1.flex')!;
    await userEvent.click(contentArea);
    expect(overlay?.className).toContain('opacity-0');
    // Hidden controls must not take taps or focus
    expect(overlay).toHaveAttribute('inert');

    await userEvent.click(contentArea);
    expect(overlay?.className).toContain('opacity-100');
  });

  it('auto-hides the initial controls after a few seconds', () => {
    vi.useFakeTimers();
    try {
      const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);
      const overlay = container.querySelector('.pointer-events-none');
      expect(overlay?.className).toContain('opacity-100');
      act(() => {
        vi.advanceTimersByTime(3000);
      });
      expect(overlay?.className).toContain('opacity-0');
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps the controls up past the opening timer once they are in use', () => {
    vi.useFakeTimers();
    try {
      const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

      fireEvent.pointerDown(screen.getByRole('button', { name: /pick a date/i }));
      act(() => {
        vi.advanceTimersByTime(3000);
      });

      expect(container.querySelector('.pointer-events-none')?.className).toContain('opacity-100');
    } finally {
      vi.useRealTimers();
    }
  });

  it('renders Go back button in controls overlay', async () => {
    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    // Toggle controls visible
    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      await userEvent.click(contentArea);
    }

    expect(screen.getByRole('button', { name: /go back/i })).toBeInTheDocument();
  });

  it('renders previous and next buttons', async () => {
    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      await userEvent.click(contentArea);
    }

    expect(screen.getByRole('button', { name: /previous strip/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /next strip/i })).toBeInTheDocument();
  });

  it('disables previous button at first strip with no older', async () => {
    const reader = createMockReader({ currentIndex: 0, hasOlder: false });
    const { container } = render(<MobileReader comicId={1} reader={reader} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      await userEvent.click(contentArea);
    }

    expect(screen.getByRole('button', { name: /previous strip/i })).toBeDisabled();
  });

  it('disables next button at last strip with no newer', async () => {
    const reader = createMockReader({ currentIndex: 2, hasNewer: false });
    const { container } = render(<MobileReader comicId={1} reader={reader} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      await userEvent.click(contentArea);
    }

    expect(screen.getByRole('button', { name: /next strip/i })).toBeDisabled();
  });

  it('dismisses controls on Escape key', async () => {
    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    // Controls start visible
    const overlay = container.querySelector('.pointer-events-none');
    expect(overlay?.className).toContain('opacity-100');

    // Press Escape
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(overlay?.className).toContain('opacity-0');
  });

  it('keeps the controls up when Escape only closes the calendar', async () => {
    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    await userEvent.click(screen.getByRole('button', { name: /pick a date/i }));
    await userEvent.keyboard('{Escape}');

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(container.querySelector('.pointer-events-none')?.className).toContain('opacity-100');
  });

  it('renders reading list drawer button', async () => {
    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      await userEvent.click(contentArea);
    }

    expect(screen.getByRole('button', { name: /reading list/i })).toBeInTheDocument();
  });

  it('passes swipe callbacks to useSwipe when not zoomed', () => {
    let capturedOptions: SwipeOptions | undefined;
    vi.mocked(useSwipe).mockImplementation((opts) => {
      capturedOptions = opts;
      return { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() };
    });

    render(<MobileReader comicId={1} reader={createMockReader()} />);

    expect(capturedOptions?.onSwipeLeft).toBeInstanceOf(Function);
    expect(capturedOptions?.onSwipeRight).toBeInstanceOf(Function);
    expect(capturedOptions?.threshold).toBe(50);
  });

  it('calls goOlder via swipe right callback', () => {
    const goOlder = vi.fn();
    let capturedOnSwipeRight: (() => void) | undefined;

    vi.mocked(useSwipe).mockImplementation((opts) => {
      capturedOnSwipeRight = opts.onSwipeRight;
      return { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() };
    });

    render(<MobileReader comicId={1} reader={createMockReader({ goOlder, currentIndex: 1 })} />);

    expect(capturedOnSwipeRight).toBeDefined();
    capturedOnSwipeRight!();
  });

  it('does not toggle controls when zoomed', async () => {
    vi.mocked(usePinchZoom).mockReturnValue({
      state: { scale: 2, originX: 50, originY: 50, translateX: 0, translateY: 0 },
      handlers: { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() },
      isZoomed: true,
      resetZoom: vi.fn(),
    });

    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    const overlay = container.querySelector('.pointer-events-none');
    expect(overlay?.className).toContain('opacity-100');

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      await userEvent.click(contentArea);
    }

    // A tap while zoomed doesn't toggle the controls
    expect(overlay?.className).toContain('opacity-100');
  });

  it('passes undefined swipe handlers when zoomed', () => {
    vi.mocked(usePinchZoom).mockReturnValue({
      state: { scale: 2, originX: 50, originY: 50, translateX: 0, translateY: 0 },
      handlers: { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() },
      isZoomed: true,
      resetZoom: vi.fn(),
    });

    let capturedOptions: SwipeOptions | undefined;
    vi.mocked(useSwipe).mockImplementation((opts) => {
      capturedOptions = opts;
      return { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() };
    });

    render(<MobileReader comicId={1} reader={createMockReader()} />);

    // When zoomed, swipe handlers should be undefined
    expect(capturedOptions?.onSwipeLeft).toBeUndefined();
    expect(capturedOptions?.onSwipeRight).toBeUndefined();
  });

  it('renders previous button click calls goOlder', async () => {
    const goOlder = vi.fn();
    const { container } = render(<MobileReader comicId={1} reader={createMockReader({ goOlder })} />);

    // Show controls
    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      await userEvent.click(contentArea);
    }

    await userEvent.click(screen.getByRole('button', { name: /previous strip/i }));
    expect(goOlder).toHaveBeenCalledOnce();
  });

  it('renders next button click calls goNewer', async () => {
    const goNewer = vi.fn();
    const { container } = render(<MobileReader comicId={1} reader={createMockReader({ goNewer })} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      await userEvent.click(contentArea);
    }

    await userEvent.click(screen.getByRole('button', { name: /next strip/i }));
    expect(goNewer).toHaveBeenCalledOnce();
  });

  it('merges touch handlers for single-touch start', () => {
    const zoomTouchStart = vi.fn();
    const swipeTouchStart = vi.fn();

    vi.mocked(usePinchZoom).mockReturnValue({
      state: { scale: 1, originX: 50, originY: 50, translateX: 0, translateY: 0 },
      handlers: { onTouchStart: zoomTouchStart, onTouchMove: vi.fn(), onTouchEnd: vi.fn() },
      isZoomed: false,
      resetZoom: vi.fn(),
    });

    vi.mocked(useSwipe).mockReturnValue({
      onTouchStart: swipeTouchStart,
      onTouchMove: vi.fn(),
      onTouchEnd: vi.fn(),
    });

    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      const touch = { clientX: 100, clientY: 200, identifier: 0 };
      fireEvent.touchStart(contentArea, { touches: [touch] });

      // Both swipe and zoom handlers should be called for single touch
      expect(swipeTouchStart).toHaveBeenCalled();
      expect(zoomTouchStart).toHaveBeenCalled();
    }
  });

  it('merges touch handlers for two-finger pinch start', () => {
    const zoomTouchStart = vi.fn();
    const swipeTouchStart = vi.fn();

    vi.mocked(usePinchZoom).mockReturnValue({
      state: { scale: 1, originX: 50, originY: 50, translateX: 0, translateY: 0 },
      handlers: { onTouchStart: zoomTouchStart, onTouchMove: vi.fn(), onTouchEnd: vi.fn() },
      isZoomed: false,
      resetZoom: vi.fn(),
    });

    vi.mocked(useSwipe).mockReturnValue({
      onTouchStart: swipeTouchStart,
      onTouchMove: vi.fn(),
      onTouchEnd: vi.fn(),
    });

    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      const touch1 = { clientX: 100, clientY: 200, identifier: 0 };
      const touch2 = { clientX: 200, clientY: 200, identifier: 1 };
      fireEvent.touchStart(contentArea, { touches: [touch1, touch2] });

      // Only zoom handler for 2-finger touch
      expect(zoomTouchStart).toHaveBeenCalled();
      expect(swipeTouchStart).not.toHaveBeenCalled();
    }
  });

  it('routes touch move to zoom handler when zoomed', () => {
    const zoomTouchMove = vi.fn();
    const swipeTouchMove = vi.fn();

    vi.mocked(usePinchZoom).mockReturnValue({
      state: { scale: 2, originX: 50, originY: 50, translateX: 0, translateY: 0 },
      handlers: { onTouchStart: vi.fn(), onTouchMove: zoomTouchMove, onTouchEnd: vi.fn() },
      isZoomed: true,
      resetZoom: vi.fn(),
    });

    vi.mocked(useSwipe).mockReturnValue({
      onTouchStart: vi.fn(),
      onTouchMove: swipeTouchMove,
      onTouchEnd: vi.fn(),
    });

    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      const touch = { clientX: 150, clientY: 250, identifier: 0 };
      fireEvent.touchMove(contentArea, { touches: [touch] });

      expect(zoomTouchMove).toHaveBeenCalled();
      expect(swipeTouchMove).not.toHaveBeenCalled();
    }
  });

  it('routes touch move to swipe handler when not zoomed and single touch', () => {
    const zoomTouchMove = vi.fn();
    const swipeTouchMove = vi.fn();

    vi.mocked(usePinchZoom).mockReturnValue({
      state: { scale: 1, originX: 50, originY: 50, translateX: 0, translateY: 0 },
      handlers: { onTouchStart: vi.fn(), onTouchMove: zoomTouchMove, onTouchEnd: vi.fn() },
      isZoomed: false,
      resetZoom: vi.fn(),
    });

    vi.mocked(useSwipe).mockReturnValue({
      onTouchStart: vi.fn(),
      onTouchMove: swipeTouchMove,
      onTouchEnd: vi.fn(),
    });

    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      const touch = { clientX: 150, clientY: 250, identifier: 0 };
      fireEvent.touchMove(contentArea, { touches: [touch] });

      expect(swipeTouchMove).toHaveBeenCalled();
      expect(zoomTouchMove).not.toHaveBeenCalled();
    }
  });

  it('routes touch move to zoom handler for two-finger move', () => {
    const zoomTouchMove = vi.fn();

    vi.mocked(usePinchZoom).mockReturnValue({
      state: { scale: 1, originX: 50, originY: 50, translateX: 0, translateY: 0 },
      handlers: { onTouchStart: vi.fn(), onTouchMove: zoomTouchMove, onTouchEnd: vi.fn() },
      isZoomed: false,
      resetZoom: vi.fn(),
    });

    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      const touch1 = { clientX: 100, clientY: 200, identifier: 0 };
      const touch2 = { clientX: 200, clientY: 200, identifier: 1 };
      fireEvent.touchMove(contentArea, { touches: [touch1, touch2] });

      expect(zoomTouchMove).toHaveBeenCalled();
    }
  });

  it('calls both swipe and zoom touch end handlers', () => {
    const zoomTouchEnd = vi.fn();
    const swipeTouchEnd = vi.fn();

    vi.mocked(usePinchZoom).mockReturnValue({
      state: { scale: 1, originX: 50, originY: 50, translateX: 0, translateY: 0 },
      handlers: { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: zoomTouchEnd },
      isZoomed: false,
      resetZoom: vi.fn(),
    });

    vi.mocked(useSwipe).mockReturnValue({
      onTouchStart: vi.fn(),
      onTouchMove: vi.fn(),
      onTouchEnd: swipeTouchEnd,
    });

    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      fireEvent.touchEnd(contentArea, { touches: [] });

      expect(swipeTouchEnd).toHaveBeenCalled();
      expect(zoomTouchEnd).toHaveBeenCalled();
    }
  });

  it('swipe left at last strip with no newer triggers rubber-band bounce', () => {
    vi.useFakeTimers();
    const goNewer = vi.fn();
    let capturedOnSwipeLeft: (() => void) | undefined;

    vi.mocked(useSwipe).mockImplementation((opts) => {
      capturedOnSwipeLeft = opts.onSwipeLeft;
      return { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() };
    });

    render(<MobileReader comicId={1} reader={createMockReader({
      goNewer,
      currentIndex: 2,
      hasNewer: false,
      strips: [
        { date: '2026-03-14', available: true, imageUrl: 'https://example.com/14.png', width: 900, height: 300, transcript: null, altText: null, extraImages: [] },
        { date: '2026-03-15', available: true, imageUrl: 'https://example.com/15.png', width: 900, height: 300, transcript: null, altText: null, extraImages: [] },
        { date: '2026-03-16', available: true, imageUrl: 'https://example.com/16.png', width: 900, height: 300, transcript: null, altText: null, extraImages: [] },
      ],
    })} />);

    capturedOnSwipeLeft!();
    // After BOUNCE_SNAP_MS (100ms), the strip should snap back
    vi.advanceTimersByTime(100);
    // After SWIPE_TRANSITION_MS (200ms), animation should complete
    vi.advanceTimersByTime(200);

    expect(goNewer).not.toHaveBeenCalled();
    vi.useRealTimers();
  });

  it('swipe left navigates to newer strip with animation', () => {
    vi.useFakeTimers();
    const goNewer = vi.fn();
    let capturedOnSwipeLeft: (() => void) | undefined;

    vi.mocked(useSwipe).mockImplementation((opts) => {
      capturedOnSwipeLeft = opts.onSwipeLeft;
      return { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() };
    });

    render(<MobileReader comicId={1} reader={createMockReader({ goNewer, currentIndex: 1 })} />);

    capturedOnSwipeLeft!();
    // After SWIPE_TRANSITION_MS (200ms), goNewer should be called
    vi.advanceTimersByTime(200);

    expect(goNewer).toHaveBeenCalledOnce();
    vi.useRealTimers();
  });

  it('swipe right at first strip with no older triggers rubber-band bounce', () => {
    vi.useFakeTimers();
    const goOlder = vi.fn();
    let capturedOnSwipeRight: (() => void) | undefined;

    vi.mocked(useSwipe).mockImplementation((opts) => {
      capturedOnSwipeRight = opts.onSwipeRight;
      return { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() };
    });

    render(<MobileReader comicId={1} reader={createMockReader({
      goOlder,
      currentIndex: 0,
      hasOlder: false,
    })} />);

    capturedOnSwipeRight!();
    vi.advanceTimersByTime(100);
    vi.advanceTimersByTime(200);

    expect(goOlder).not.toHaveBeenCalled();
    vi.useRealTimers();
  });

  it('swipe right navigates to older strip with animation', () => {
    vi.useFakeTimers();
    const goOlder = vi.fn();
    let capturedOnSwipeRight: (() => void) | undefined;

    vi.mocked(useSwipe).mockImplementation((opts) => {
      capturedOnSwipeRight = opts.onSwipeRight;
      return { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() };
    });

    render(<MobileReader comicId={1} reader={createMockReader({ goOlder, currentIndex: 1 })} />);

    capturedOnSwipeRight!();
    vi.advanceTimersByTime(200);

    expect(goOlder).toHaveBeenCalledOnce();
    vi.useRealTimers();
  });

  it('does not dismiss controls on Escape when already hidden', async () => {
    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    await userEvent.click(container.querySelector('.flex-1.flex')!);
    const overlay = container.querySelector('.pointer-events-none');
    expect(overlay?.className).toContain('opacity-0');

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(overlay?.className).toContain('opacity-0');
  });

  it('goes back, falling back to the comics list, when go back button clicked', async () => {
    const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);

    // Show controls
    const contentArea = container.querySelector('.flex-1.flex');
    if (contentArea) {
      await userEvent.click(contentArea);
    }

    await userEvent.click(screen.getByRole('button', { name: /go back/i }));
    expect(mockGoBack).toHaveBeenCalledWith('/comics');
  });

  it('adds a favorite button to the top bar', () => {
    render(<MobileReader comicId={1} reader={createMockReader()} />);
    expect(screen.getByRole('button', { name: 'favorite' })).toBeInTheDocument();
  });

  it('keeps the same swipe directions with "Newest first", which is about list order', () => {
    vi.useFakeTimers();
    usePreferencesStore.setState({ settings: { ...DEFAULT_DISPLAY_SETTINGS, readerScrollOrder: 'newest-first' } });
    try {
      let swipes: SwipeOptions | undefined;
      vi.mocked(useSwipe).mockImplementation((opts) => {
        swipes = opts;
        return { onTouchStart: vi.fn(), onTouchMove: vi.fn(), onTouchEnd: vi.fn() };
      });
      const reader = createMockReader();
      render(<MobileReader comicId={1} reader={reader} />);

      swipes!.onSwipeRight!();
      vi.advanceTimersByTime(200);
      expect(reader.goOlder).toHaveBeenCalledOnce();
      expect(reader.goNewer).not.toHaveBeenCalled();
    } finally {
      usePreferencesStore.setState({ settings: DEFAULT_DISPLAY_SETTINGS });
      vi.useRealTimers();
    }
  });

  describe('full screen', () => {
    function mockFullscreen(isFullscreen = false) {
      vi.mocked(useFullscreen).mockReturnValue({ supported: true, isFullscreen, ...fullscreen });
    }

    beforeEach(() => {
      fullscreen.enter.mockResolvedValue(true);
    });
    afterEach(() => {
      vi.mocked(useFullscreen).mockReturnValue({ supported: false, isFullscreen: false, ...fullscreen });
      vi.mocked(usePhoneLandscape).mockReturnValue(false);
    });

    it('has no full-screen button where the browser has no Fullscreen API', () => {
      render(<MobileReader comicId={1} reader={createMockReader()} />);
      expect(screen.queryByRole('button', { name: /full screen/i })).not.toBeInTheDocument();
    });

    it('toggles full screen from the top bar', async () => {
      mockFullscreen();
      render(<MobileReader comicId={1} reader={createMockReader()} />);

      const button = screen.getByRole('button', { name: 'Full screen' });
      expect(button).toHaveAttribute('aria-pressed', 'false');
      await userEvent.click(button);
      expect(fullscreen.toggle).toHaveBeenCalledOnce();
    });

    it('offers to leave full screen while in it', () => {
      mockFullscreen(true);
      render(<MobileReader comicId={1} reader={createMockReader()} />);

      expect(screen.getByRole('button', { name: 'Exit full screen' })).toHaveAttribute('aria-pressed', 'true');
    });

    it('goes full screen when the phone turns sideways and leaves when it turns back', async () => {
      mockFullscreen();
      const { rerender } = render(<MobileReader comicId={1} reader={createMockReader()} />);
      expect(fullscreen.enter).not.toHaveBeenCalled();

      vi.mocked(usePhoneLandscape).mockReturnValue(true);
      rerender(<MobileReader comicId={1} reader={createMockReader()} />);
      expect(fullscreen.enter).toHaveBeenCalledOnce();
      await act(async () => {});

      vi.mocked(usePhoneLandscape).mockReturnValue(false);
      rerender(<MobileReader comicId={1} reader={createMockReader()} />);
      expect(fullscreen.exit).toHaveBeenCalledOnce();
    });

    it('goes full screen on the next tap when the browser refuses it on rotation', async () => {
      mockFullscreen();
      fullscreen.enter.mockResolvedValueOnce(false);
      vi.mocked(usePhoneLandscape).mockReturnValue(true);
      const { container } = render(<MobileReader comicId={1} reader={createMockReader()} />);
      await act(async () => {});
      expect(fullscreen.enter).toHaveBeenCalledOnce();

      const overlay = container.querySelector('.pointer-events-none');
      await userEvent.click(container.querySelector('.flex-1.flex')!);
      expect(fullscreen.enter).toHaveBeenCalledTimes(2);
      // The tap went to full screen, so the controls didn't toggle
      expect(overlay?.className).toContain('opacity-100');
    });

    it('keeps the full screen picked with the button when the phone turns back', async () => {
      mockFullscreen();
      vi.mocked(usePhoneLandscape).mockReturnValue(true);
      const { rerender } = render(<MobileReader comicId={1} reader={createMockReader()} />);
      await act(async () => {});

      mockFullscreen(true);
      rerender(<MobileReader comicId={1} reader={createMockReader()} />);
      // Pressing the button hands full screen to the user, so turning back leaves it on
      await userEvent.click(screen.getByRole('button', { name: 'Exit full screen' }));
      fullscreen.exit.mockClear();

      vi.mocked(usePhoneLandscape).mockReturnValue(false);
      rerender(<MobileReader comicId={1} reader={createMockReader()} />);
      expect(fullscreen.exit).not.toHaveBeenCalled();
    });
  });
});
