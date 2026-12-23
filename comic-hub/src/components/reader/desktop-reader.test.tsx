import { render, screen, fireEvent, act } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useVirtualizer } from '@tanstack/react-virtual';
import { DesktopReader } from './desktop-reader';
import type { useReader, Strip } from '@/hooks/use-reader';
import { usePreferencesStore } from '@/stores/preferences-store';
import { DEFAULT_DISPLAY_SETTINGS } from '@/lib/preferences-defaults';

// jsdom doesn't implement scrollIntoView or IntersectionObserver
HTMLElement.prototype.scrollIntoView = vi.fn();

// The rendered indexes the virtualizer reports (overscan included); tests move them
const virtual = vi.hoisted(() => ({
  rendered: [0, 1],
  scrollToIndex: vi.fn(),
}));

vi.mock('@tanstack/react-virtual', () => ({
  useVirtualizer: vi.fn(() => ({
    scrollToIndex: virtual.scrollToIndex,
    getTotalSize: () => 1000,
    getVirtualItems: () =>
      virtual.rendered.map((index) => ({ index, start: index * 300, size: 300, key: String(index) })),
    measureElement: vi.fn(),
  })),
}));

vi.mock('@/generated/graphql', () => ({
  useGetStripAvailabilityQuery: vi.fn().mockReturnValue({ data: undefined }),
  useGetUserPreferencesQuery: vi.fn().mockReturnValue({ data: null, isLoading: false }),
}));

vi.mock('./favorite-button', () => ({
  FavoriteButton: () => <button type="button">favorite</button>,
}));

const mockGoBack = vi.hoisted(() => vi.fn());
vi.mock('@/lib/navigation-history', () => ({
  useGoBack: () => mockGoBack,
}));

import { toast } from 'sonner';
import { imageSrc } from '@/test/test-utils';

vi.mock('sonner', () => ({
  toast: { info: vi.fn() },
}));

function createMockReader(overrides?: Partial<ReturnType<typeof useReader>>): ReturnType<typeof useReader> {
  return {
    strips: [
      { date: '2026-03-14', available: true, imageUrl: 'https://example.com/14.png', width: 900, height: 300, transcript: null, altText: null, extraImages: [] },
      { date: '2026-03-15', available: true, imageUrl: 'https://example.com/15.png', width: 900, height: 300, transcript: null, altText: null, extraImages: [] },
    ],
    currentIndex: 0,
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

/** `count` consecutive daily strips ending on 2026-03-31. */
function stripsEndingMarch31(count: number): Strip[] {
  return Array.from({ length: count }, (_, i) => {
    const d = new Date(Date.UTC(2026, 2, 31 - (count - 1 - i)));
    const date = d.toISOString().slice(0, 10);
    return { date, available: true, imageUrl: `https://example.com/${date}.png`, width: 900, height: 300, transcript: null, altText: null, extraImages: [] };
  });
}

/** Opens the bar's More menu and returns one of its items. */
async function moreItem(name: RegExp) {
  await userEvent.click(screen.getByRole('button', { name: /^More/ }));
  return screen.getByRole('menuitem', { name });
}

const range = (from: number, to: number) => Array.from({ length: to - from + 1 }, (_, i) => from + i);

describe('DesktopReader', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    virtual.rendered = [0, 1];
  });

  it('renders comic name in header', () => {
    render(<DesktopReader comicId={1} reader={createMockReader()} />);
    expect(screen.getByText('Garfield')).toBeInTheDocument();
  });

  it('renders loading skeletons when isLoading is true', () => {
    const reader = createMockReader({ isLoading: true });
    const { container } = render(<DesktopReader comicId={1} reader={reader} />);

    // StripSkeleton renders when loading
    expect(container.querySelectorAll('[data-slot="skeleton"]').length).toBeGreaterThanOrEqual(1);
  });

  it('renders strip cards for each virtual item', () => {
    render(<DesktopReader comicId={1} reader={createMockReader()} />);

    // Should render 2 strips from the virtualizer mock
    const images = screen.getAllByRole('img');
    expect(images.length).toBe(2);
  });

  it('shows toast when goToFirst returns already', () => {
    const reader = createMockReader({ goToFirst: vi.fn().mockReturnValue('already') });
    render(<DesktopReader comicId={1} reader={reader} />);

    fireEvent.keyDown(window, { key: 'Home' });
    expect(toast.info).toHaveBeenCalledWith('Already at the first strip');
  });

  it('shows toast when goToLast returns already', () => {
    const reader = createMockReader({ goToLast: vi.fn().mockReturnValue('already') });
    render(<DesktopReader comicId={1} reader={reader} />);

    fireEvent.keyDown(window, { key: 'End' });
    expect(toast.info).toHaveBeenCalledWith('Already at the latest strip');
  });

  it('calls goToRandom on R key', () => {
    const goToRandom = vi.fn();
    render(<DesktopReader comicId={1} reader={createMockReader({ goToRandom })} />);

    fireEvent.keyDown(window, { key: 'r' });
    expect(goToRandom).toHaveBeenCalledOnce();
  });

  it('does not call goToRandom on Ctrl+R', () => {
    const goToRandom = vi.fn();
    render(<DesktopReader comicId={1} reader={createMockReader({ goToRandom })} />);

    fireEvent.keyDown(window, { key: 'r', ctrlKey: true });
    expect(goToRandom).not.toHaveBeenCalled();
  });

  it('goes back on Escape', () => {
    mockGoBack.mockClear();
    render(<DesktopReader comicId={1} reader={createMockReader()} />);

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(mockGoBack).toHaveBeenCalledOnce();
  });

  it('renders with strips that have no dimensions (fallback aspect)', () => {
    const reader = createMockReader({
      strips: [
        { date: '2026-03-14', available: true, imageUrl: 'https://example.com/14.png', width: null, height: null, transcript: null, altText: null, extraImages: [] },
        { date: '2026-03-15', available: true, imageUrl: 'https://example.com/15.png', width: null, height: null, transcript: null, altText: null, extraImages: [] },
      ],
    });
    render(<DesktopReader comicId={1} reader={reader} />);
    expect(screen.getByText('Garfield')).toBeInTheDocument();
  });

  it('calls goToFirst from the More menu', async () => {
    const goToFirst = vi.fn().mockReturnValue('scrolled');
    render(<DesktopReader comicId={1} reader={createMockReader({ goToFirst })} />);

    await userEvent.click(await moreItem(/first strip/i));
    expect(goToFirst).toHaveBeenCalled();
  });

  it('calls goToLast from the More menu', async () => {
    const goToLast = vi.fn().mockReturnValue('scrolled');
    render(<DesktopReader comicId={1} reader={createMockReader({ goToLast })} />);

    await userEvent.click(await moreItem(/latest strip/i));
    expect(goToLast).toHaveBeenCalled();
  });

  it('handles metaKey+R without calling goToRandom', () => {
    const goToRandom = vi.fn();
    render(<DesktopReader comicId={1} reader={createMockReader({ goToRandom })} />);

    fireEvent.keyDown(window, { key: 'R', metaKey: true });
    expect(goToRandom).not.toHaveBeenCalled();
  });

  it('passes currentDate as null when currentIndex is out of bounds', () => {
    const reader = createMockReader({ currentIndex: 5 }); // out of bounds for 2 strips
    render(<DesktopReader comicId={1} reader={reader} />);
    // Should render without crashing — DatePickerPopover receives null
    expect(screen.getByText('Garfield')).toBeInTheDocument();
  });

  it('ignores keyboard events from input elements', () => {
    const goToRandom = vi.fn();
    render(
      <div>
        <DesktopReader comicId={1} reader={createMockReader({ goToRandom })} />
        <input data-testid="test-input" />
      </div>,
    );

    const input = screen.getByTestId('test-input');
    fireEvent.keyDown(input, { key: 'r' });
    expect(goToRandom).not.toHaveBeenCalled();
  });

  it('steps older with the left arrow and newer with the right', () => {
    const reader = createMockReader();
    render(<DesktopReader comicId={1} reader={reader} />);

    fireEvent.keyDown(window, { key: 'ArrowLeft' });
    expect(reader.goOlder).toHaveBeenCalledOnce();
    expect(reader.goNewer).not.toHaveBeenCalled();
    fireEvent.keyDown(window, { key: 'ArrowRight' });
    expect(reader.goNewer).toHaveBeenCalledOnce();
  });

  it('ignores Home, End and R while the full-screen view is open', () => {
    const reader = createMockReader();
    render(<DesktopReader comicId={1} reader={reader} />);

    fireEvent.keyDown(window, { key: 'f' });
    for (const key of ['Home', 'End', 'r']) fireEvent.keyDown(window, { key });

    expect(reader.goToFirst).not.toHaveBeenCalled();
    expect(reader.goToLast).not.toHaveBeenCalled();
    expect(reader.goToRandom).not.toHaveBeenCalled();
  });

  it('leaves keys to an open menu', async () => {
    const reader = createMockReader();
    render(<DesktopReader comicId={1} reader={reader} />);

    fireEvent.keyDown(await moreItem(/first strip/i), { key: 'ArrowRight' });

    expect(reader.goNewer).not.toHaveBeenCalled();
  });

  describe('virtualizer setup', () => {
    it('keys strips by date and anchors the view when strips are added', () => {
      const reader = createMockReader();
      render(<DesktopReader comicId={1} reader={reader} />);

      const options = vi.mocked(useVirtualizer).mock.calls.at(-1)![0];
      expect(options.anchorTo).toBe('end');
      expect(options.getItemKey!(1)).toBe('2026-03-15');
    });
  });

  describe('scrolling to the current strip', () => {
    it('jumps to the current strip on first render', () => {
      render(<DesktopReader comicId={1} reader={createMockReader({ currentIndex: 1 })} />);

      expect(virtual.scrollToIndex).toHaveBeenCalledOnce();
      expect(virtual.scrollToIndex).toHaveBeenCalledWith(1, { align: 'center', behavior: 'auto' });
    });

    it('opens a strip taller than the view at its top', () => {
      const extraImages = [{ url: '/2', width: 900, height: 1200, altText: null }];
      const [first, ...rest] = stripsEndingMarch31(3);
      render(<DesktopReader comicId={1} reader={createMockReader({ strips: [{ ...first, extraImages }, ...rest], currentIndex: 0 })} />);

      expect(virtual.scrollToIndex).toHaveBeenCalledWith(0, { align: 'start', behavior: 'auto' });
      const options = vi.mocked(useVirtualizer).mock.calls.at(-1)![0];
      expect(options.estimateSize(0)).toBeGreaterThan(options.estimateSize(1) + 1000);
    });

    it('stays with a tall strip while the reader is anywhere in it', () => {
      vi.useFakeTimers();
      vi.mocked(useVirtualizer).mockReturnValue({
        scrollToIndex: virtual.scrollToIndex,
        getTotalSize: () => 10_600,
        getVirtualItems: () => [{ index: 0, start: 0, size: 300, key: '0' }, { index: 1, start: 300, size: 10_000, key: '1' }, { index: 2, start: 10_300, size: 300, key: '2' }],
        measureElement: vi.fn(),
      } as unknown as ReturnType<typeof useVirtualizer>);
      try {
        const setCurrentIndex = vi.fn();
        const { container } = render(
          <DesktopReader comicId={1} reader={createMockReader({ strips: stripsEndingMarch31(3), currentIndex: 0, setCurrentIndex })} />,
        );
        const scrollEl = container.firstChild as HTMLElement;
        Object.defineProperty(scrollEl, 'clientHeight', { value: 600 });

        scrollEl.scrollTop = 400; // the first screen of the tall strip, nearest the middle of the one above
        fireEvent.wheel(scrollEl);
        fireEvent.scroll(scrollEl);
        act(() => vi.advanceTimersByTime(150));
        expect(setCurrentIndex).toHaveBeenCalledWith(1);
      } finally {
        vi.useRealTimers();
        vi.mocked(useVirtualizer).mockReset();
      }
    });

    it('does not scroll when older strips shift the current index', () => {
      const strips = stripsEndingMarch31(21);
      const { rerender } = render(
        <DesktopReader comicId={1} reader={createMockReader({ strips: strips.slice(10), currentIndex: 5 })} />,
      );
      virtual.scrollToIndex.mockClear();

      // Ten older strips prepended; the reader is on the same strip at a new index
      rerender(<DesktopReader comicId={1} reader={createMockReader({ strips, currentIndex: 15 })} />);

      expect(virtual.scrollToIndex).not.toHaveBeenCalled();
    });

    it('smooth-scrolls when the reader moves to a different strip', () => {
      const strips = stripsEndingMarch31(21);
      const { rerender } = render(<DesktopReader comicId={1} reader={createMockReader({ strips, currentIndex: 20 })} />);
      virtual.scrollToIndex.mockClear();

      rerender(<DesktopReader comicId={1} reader={createMockReader({ strips, currentIndex: 0 })} />);

      expect(virtual.scrollToIndex).toHaveBeenCalledWith(0, { align: 'center', behavior: 'smooth' });
    });

    it('records a scrolled-to strip without scrolling back to it', () => {
      vi.useFakeTimers();
      try {
        const strips = stripsEndingMarch31(21);
        const setCurrentIndex = vi.fn();
        virtual.rendered = range(8, 12);
        const { container, rerender } = render(
          <DesktopReader comicId={1} reader={createMockReader({ strips, currentIndex: 10, setCurrentIndex })} />,
        );
        virtual.scrollToIndex.mockClear();
        const scrollEl = container.firstChild as HTMLElement;
        Object.defineProperty(scrollEl, 'clientHeight', { value: 600 });

        scrollEl.scrollTop = 11 * 300 + 150 - 300; // centre of strip 11
        fireEvent.wheel(scrollEl);
        fireEvent.scroll(scrollEl);
        act(() => vi.advanceTimersByTime(150));
        expect(setCurrentIndex).toHaveBeenCalledWith(11);

        rerender(<DesktopReader comicId={1} reader={createMockReader({ strips, currentIndex: 11, setCurrentIndex })} />);
        expect(virtual.scrollToIndex).not.toHaveBeenCalled();
      } finally {
        vi.useRealTimers();
      }
    });
  });

  it('keeps the strip it jumped to until the reader scrolls', () => {
    vi.useFakeTimers();
    try {
      const setCurrentIndex = vi.fn();
      virtual.rendered = range(8, 12);
      const { container } = render(
        <DesktopReader comicId={1} reader={createMockReader({ strips: stripsEndingMarch31(21), currentIndex: 10, setCurrentIndex })} />,
      );

      fireEvent.scroll(container.firstChild as HTMLElement); // the jump's own scroll
      act(() => vi.advanceTimersByTime(150));

      expect(setCurrentIndex).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  describe('infinite scroll', () => {
    const strips = stripsEndingMarch31(21);

    it('loads older strips when the first strip is rendered', () => {
      const reader = createMockReader({ strips, currentIndex: 2 });
      virtual.rendered = range(0, 5);

      render(<DesktopReader comicId={1} reader={reader} />);

      expect(reader.loadOlder).toHaveBeenCalledOnce();
      expect(reader.loadNewer).not.toHaveBeenCalled();
    });

    it('loads newer strips when the last strip is rendered', () => {
      const reader = createMockReader({ strips, currentIndex: 18 });
      virtual.rendered = range(15, 20);

      render(<DesktopReader comicId={1} reader={reader} />);

      expect(reader.loadNewer).toHaveBeenCalledOnce();
      expect(reader.loadOlder).not.toHaveBeenCalled();
    });

    it('loads one direction at a time when both ends are rendered', () => {
      const reader = createMockReader({ strips: strips.slice(0, 3), currentIndex: 1 });
      virtual.rendered = [0, 1, 2];

      render(<DesktopReader comicId={1} reader={reader} />);

      expect(reader.loadOlder).toHaveBeenCalledOnce();
      expect(reader.loadNewer).not.toHaveBeenCalled();
    });

    it('does not load while a page is being fetched', () => {
      const older = createMockReader({ strips: strips.slice(0, 3), isFetchingOlder: true });
      const newer = createMockReader({ strips: strips.slice(0, 3), isFetchingNewer: true });
      virtual.rendered = [0, 1, 2];

      render(<DesktopReader comicId={1} reader={older} />);
      render(<DesktopReader comicId={1} reader={newer} />);

      for (const reader of [older, newer]) {
        expect(reader.loadOlder).not.toHaveBeenCalled();
        expect(reader.loadNewer).not.toHaveBeenCalled();
      }
    });

    it('does not load at the ends of the archive', () => {
      const reader = createMockReader({ strips: strips.slice(0, 3), hasOlder: false, hasNewer: false });
      virtual.rendered = [0, 1, 2];

      render(<DesktopReader comicId={1} reader={reader} />);

      expect(reader.loadOlder).not.toHaveBeenCalled();
      expect(reader.loadNewer).not.toHaveBeenCalled();
    });

    it('does not load when the rendered strips are away from both ends', () => {
      const reader = createMockReader({ strips, currentIndex: 10 });
      virtual.rendered = range(7, 13);

      const { rerender } = render(<DesktopReader comicId={1} reader={reader} />);
      rerender(<DesktopReader comicId={1} reader={reader} />);
      rerender(<DesktopReader comicId={1} reader={reader} />);

      expect(reader.loadOlder).not.toHaveBeenCalled();
      expect(reader.loadNewer).not.toHaveBeenCalled();
    });

    it('waits for the view to reach the current strip before loading', () => {
      // Opening on the newest strip: the first render is laid out from the top
      const reader = createMockReader({ strips, currentIndex: 20, hasNewer: false });
      virtual.rendered = range(0, 5);
      const { rerender } = render(<DesktopReader comicId={1} reader={reader} />);

      expect(reader.loadOlder).not.toHaveBeenCalled();

      // The scroll to the current strip lands
      virtual.rendered = range(16, 20);
      rerender(<DesktopReader comicId={1} reader={reader} />);

      expect(reader.loadOlder).not.toHaveBeenCalled();
      expect(reader.loadNewer).not.toHaveBeenCalled();
    });

    it('stops loading once the anchored page lands (no runaway loop)', () => {
      const reader = createMockReader({ strips, currentIndex: 2 });
      virtual.rendered = range(0, 5);
      const { rerender } = render(<DesktopReader comicId={1} reader={reader} />);
      expect(reader.loadOlder).toHaveBeenCalledOnce();

      // The page is in flight: re-renders must not ask again
      rerender(<DesktopReader comicId={1} reader={{ ...reader, isFetchingOlder: true }} />);
      rerender(<DesktopReader comicId={1} reader={{ ...reader, isFetchingOlder: true }} />);

      // 20 older strips land; anchoring keeps the same strips in view at new indexes
      const more = [...stripsEndingMarch31(41).slice(0, 20), ...strips];
      virtual.rendered = range(20, 25);
      rerender(<DesktopReader comicId={1} reader={{ ...reader, strips: more, currentIndex: 22 }} />);

      expect(reader.loadOlder).toHaveBeenCalledOnce();
    });
  });

  describe('keyboard and fullscreen', () => {
    it('steps one strip with J and K', () => {
      const reader = createMockReader();
      render(<DesktopReader comicId={1} reader={reader} />);

      fireEvent.keyDown(window, { key: 'j' });
      expect(reader.goNewer).toHaveBeenCalledOnce();
      fireEvent.keyDown(window, { key: 'K' });
      expect(reader.goOlder).toHaveBeenCalledOnce();
    });

    it('steps with the Prev and Next buttons', () => {
      const reader = createMockReader();
      render(<DesktopReader comicId={1} reader={reader} />);

      fireEvent.click(screen.getByRole('button', { name: 'Previous strip' }));
      fireEvent.click(screen.getByRole('button', { name: 'Next strip' }));
      expect(reader.goOlder).toHaveBeenCalledOnce();
      expect(reader.goNewer).toHaveBeenCalledOnce();
    });

    it('disables Prev at the start of the archive', () => {
      render(<DesktopReader comicId={1} reader={createMockReader({ hasOlder: false })} />);
      expect(screen.getByRole('button', { name: 'Previous strip' })).toBeDisabled();
    });

    it('focuses the scroll area once the first strip is in view, so keys scroll it', () => {
      const { container } = render(<DesktopReader comicId={1} reader={createMockReader()} />);
      const scroller = container.querySelector('[tabindex="-1"]');
      expect(document.activeElement).toBe(scroller);
    });

    it('opens the current strip fullscreen with F and returns to the strip it ends on', () => {
      const reader = createMockReader();
      render(<DesktopReader comicId={1} reader={reader} />);

      fireEvent.keyDown(window, { key: 'f' });
      const dialog = screen.getByRole('dialog');
      expect(dialog).toBeInTheDocument();

      // Keys belong to the lightbox while it is open
      fireEvent.keyDown(window, { key: 'j' });
      expect(reader.goNewer).not.toHaveBeenCalled();

      fireEvent.click(screen.getByRole('button', { name: 'Next strip', hidden: false }));
      fireEvent.click(screen.getByRole('button', { name: /close lightbox/i }));
      expect(reader.setCurrentIndex).toHaveBeenLastCalledWith(1);
    });

    it('returns to the lightbox strip when closed with Escape', () => {
      const reader = createMockReader();
      render(<DesktopReader comicId={1} reader={reader} />);

      fireEvent.keyDown(window, { key: 'f' });
      fireEvent.keyDown(window, { key: 'ArrowRight' });
      fireEvent.keyDown(window, { key: 'Escape' });

      expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
      expect(reader.setCurrentIndex).toHaveBeenLastCalledWith(1);
      // Escape closed the lightbox; it did not also leave the reader
      expect(mockGoBack).not.toHaveBeenCalled();
    });

    it('opens a strip fullscreen when it is clicked', () => {
      render(<DesktopReader comicId={1} reader={createMockReader()} />);

      fireEvent.click(screen.getAllByRole('button', { name: /fullscreen/i }).find((b) => b.getAttribute('aria-label')?.startsWith('View'))!);
      expect(screen.getByRole('dialog')).toBeInTheDocument();
    });
  });

  describe('newest first', () => {
    const strips = stripsEndingMarch31(21);

    beforeEach(() => {
      usePreferencesStore.setState({ settings: { ...DEFAULT_DISPLAY_SETTINGS, readerScrollOrder: 'newest-first' } });
    });
    afterEach(() => {
      usePreferencesStore.setState({ settings: DEFAULT_DISPLAY_SETTINGS });
    });

    it('lists the newest strip first', () => {
      render(<DesktopReader comicId={1} reader={createMockReader()} />);

      const options = vi.mocked(useVirtualizer).mock.calls.at(-1)![0];
      expect(options.getItemKey!(0)).toBe('2026-03-15');
      expect(imageSrc(screen.getAllByRole('img')[0])).toBe('https://example.com/15.png');
    });

    it('scrolls to the current strip at its reversed position', () => {
      render(<DesktopReader comicId={1} reader={createMockReader({ strips, currentIndex: 18 })} />);

      expect(virtual.scrollToIndex).toHaveBeenCalledWith(2, { align: 'center', behavior: 'auto' });
    });

    it('reports the strip scrolled to by its reader index', () => {
      vi.useFakeTimers();
      try {
        const setCurrentIndex = vi.fn();
        virtual.rendered = range(8, 12);
        const { container } = render(
          <DesktopReader comicId={1} reader={createMockReader({ strips, currentIndex: 10, setCurrentIndex })} />,
        );
        const scrollEl = container.firstChild as HTMLElement;
        Object.defineProperty(scrollEl, 'clientHeight', { value: 600 });

        scrollEl.scrollTop = 11 * 300 + 150 - 300; // centre of list position 11
        fireEvent.wheel(scrollEl);
        fireEvent.scroll(scrollEl);
        act(() => vi.advanceTimersByTime(150));
        expect(setCurrentIndex).toHaveBeenCalledWith(9);
      } finally {
        vi.useRealTimers();
      }
    });

    it('loads newer strips at the top and older strips at the bottom', () => {
      const top = createMockReader({ strips, currentIndex: 18 });
      virtual.rendered = range(0, 5);
      const { unmount } = render(<DesktopReader comicId={1} reader={top} />);
      expect(top.loadNewer).toHaveBeenCalledOnce();
      expect(top.loadOlder).not.toHaveBeenCalled();
      unmount();

      const bottom = createMockReader({ strips, currentIndex: 2 });
      virtual.rendered = range(15, 20);
      render(<DesktopReader comicId={1} reader={bottom} />);
      expect(bottom.loadOlder).toHaveBeenCalledOnce();
      expect(bottom.loadNewer).not.toHaveBeenCalled();
    });

    it('moves down the list with J and to the top with Home', () => {
      const reader = createMockReader();
      render(<DesktopReader comicId={1} reader={reader} />);

      fireEvent.keyDown(window, { key: 'j' });
      expect(reader.goOlder).toHaveBeenCalledOnce();
      fireEvent.keyDown(window, { key: 'k' });
      expect(reader.goNewer).toHaveBeenCalledOnce();
      fireEvent.keyDown(window, { key: 'Home' });
      expect(reader.goToLast).toHaveBeenCalledOnce();
      fireEvent.keyDown(window, { key: 'End' });
      expect(reader.goToFirst).toHaveBeenCalledOnce();
    });

    it('labels the menu with the swapped shortcuts', async () => {
      render(<DesktopReader comicId={1} reader={createMockReader()} />);

      expect(await moreItem(/first strip/i)).toHaveAttribute('aria-keyshortcuts', 'End');
      expect(screen.getByRole('menuitem', { name: /latest strip/i })).toHaveAttribute('aria-keyshortcuts', 'Home');
    });
  });
});
