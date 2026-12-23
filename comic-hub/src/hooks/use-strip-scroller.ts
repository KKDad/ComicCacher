'use client';

import { useEffect, useRef } from 'react';
import { useVirtualizer } from '@tanstack/react-virtual';
import { READER_BAR_CLEARANCE } from '@/components/reader/reader-bar';
import { stackedHeight } from '@/lib/strip-size';
import type { Strip } from './use-reader';

const HEADER_HEIGHT = 56; // h-14 = 3.5rem = 56px
const STRIP_PADDING = 80; // date label, mat and vertical padding
const MAX_CONTENT_WIDTH = 768; // max-w-3xl

/** A strip's height in the list, from the size of its images. */
function estimateHeight(strip: Strip): number {
  return stackedHeight(strip, Math.min(MAX_CONTENT_WIDTH, window.innerWidth - 32)) + STRIP_PADDING;
}

/** Strips that load when the reader nears one end of the list. */
interface ListEdge {
  hasMore: boolean;
  load: () => void;
}

interface UseStripScrollerOptions {
  /** The strips, from the top of the list to the bottom. */
  strips: Strip[];
  /** The strip being read. The view scrolls to it when something other than scrolling changes it. */
  currentIndex: number;
  /** Called with the strip nearest the middle of the view once the reader stops scrolling. */
  onScrolledTo: (index: number) => void;
  above: ListEdge;
  below: ListEdge;
  isFetchingPage: boolean;
}

/**
 * The desktop reader's virtual list: scrolls to the current strip, follows the reader's own scrolling, and loads more strips
 * at either end.
 */
export function useStripScroller({ strips, currentIndex, onScrolledTo, above, below, isFetchingPage }: UseStripScrollerOptions) {
  const scrollContainerRef = useRef<HTMLDivElement>(null);
  // Date of the strip the view was last scrolled to (or scrolled onto by the reader)
  const scrolledToDate = useRef<string | null>(null);
  // Whether the reader has scrolled since the view was last moved to a strip. The newest and
  // oldest strips can't be centred, so tracking our own scroll would pick their neighbour.
  const userScrolled = useRef(false);

  // TanStack Virtual returns functions the React Compiler can't memoize safely, so it skips this hook
  // eslint-disable-next-line react-hooks/incompatible-library -- no compiler-compatible virtualizer API yet
  const virtualizer = useVirtualizer({
    count: strips.length,
    getScrollElement: () => scrollContainerRef.current,
    // Key by date so measured heights follow their strip when strips are added above it
    getItemKey: (index) => strips[index].date,
    // Keep the strip in view in place when strips are added above it
    anchorTo: 'end',
    estimateSize: (index) => estimateHeight(strips[index]),
    overscan: 3,
    paddingStart: HEADER_HEIGHT,
    paddingEnd: READER_BAR_CLEARANCE,
    scrollPaddingStart: HEADER_HEIGHT,
  });

  // Scroll to the current strip on initial load and after a jump (first, latest, a date).
  // Keyed on the date, not the index: adding strips above shifts the index but
  // not the strip being read.
  const currentDate = strips[currentIndex]?.date ?? null;
  useEffect(() => {
    if (!currentDate || currentDate === scrolledToDate.current) return;
    const isInitial = scrolledToDate.current === null;
    virtualizer.scrollToIndex(currentIndex, {
      // Centred, a strip taller than the view would open in its middle
      align: estimateHeight(strips[currentIndex]) > window.innerHeight ? 'start' : 'center',
      behavior: isInitial ? 'auto' : 'smooth',
    });
    // Focus the scroll area so PageDown, Space and the arrow keys scroll the strips
    if (isInitial) scrollContainerRef.current?.focus({ preventScroll: true });
    scrolledToDate.current = currentDate;
    userScrolled.current = false;
  }, [currentDate, currentIndex, strips, virtualizer]);

  // Track current strip from scroll position
  const debounceTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  useEffect(() => {
    if (scrolledToDate.current === null || strips.length === 0) return;

    const scrollEl = scrollContainerRef.current;
    if (!scrollEl) return;

    // Wheel, touch, scrollbar and scroll keys: any of them means the next scroll is the reader's
    const inputEvents = ['wheel', 'touchstart', 'pointerdown', 'keydown'] as const;
    const handleInput = () => {
      userScrolled.current = true;
    };

    const handleScroll = () => {
      if (!userScrolled.current) return;
      if (debounceTimerRef.current) clearTimeout(debounceTimerRef.current);
      debounceTimerRef.current = setTimeout(() => {
        // A jump made while this was waiting wins
        if (!userScrolled.current) return;
        const items = virtualizer.getVirtualItems();
        if (items.length === 0) return;

        const viewportCenter = scrollEl.scrollTop + scrollEl.clientHeight / 2;
        let closestIdx = items[0].index;
        let closestDist = Infinity;
        for (const item of items) {
          // To the strip's nearest edge, and 0 inside it: the middle of a tall strip can be further away than its neighbour's
          const dist = Math.max(item.start - viewportCenter, viewportCenter - (item.start + item.size), 0);
          if (dist < closestDist) {
            closestDist = dist;
            closestIdx = item.index;
          }
        }
        // The user is already looking at this strip; don't scroll to it again
        scrolledToDate.current = strips[closestIdx]?.date ?? scrolledToDate.current;
        onScrolledTo(closestIdx);
      }, 100);
    };

    scrollEl.addEventListener('scroll', handleScroll, { passive: true });
    for (const type of inputEvents) scrollEl.addEventListener(type, handleInput, { passive: true });
    return () => {
      for (const type of inputEvents) scrollEl.removeEventListener(type, handleInput);
      scrollEl.removeEventListener('scroll', handleScroll);
      if (debounceTimerRef.current) clearTimeout(debounceTimerRef.current);
    };
  }, [strips, onScrolledTo, virtualizer]);

  // Infinite scroll, following TanStack Virtual's infinite-scroll example: load a page
  // when the first or last rendered strip is the edge of the list, one request at a time.
  // The anchoring above keeps the view still when strips arrive at the top, so the first
  // rendered strip moves away from the edge and this doesn't fire again.
  // Nothing loads until the rendered range reaches the current strip: on open, the first
  // render is laid out from the top before the scroll to the current strip lands, and
  // loading strips above then would anchor the view on the wrong strip.
  const virtualItems = virtualizer.getVirtualItems();
  const firstRenderedIndex = virtualItems[0]?.index;
  const lastRenderedIndex = virtualItems.at(-1)?.index;
  const { hasMore: hasAbove, load: loadAbove } = above;
  const { hasMore: hasBelow, load: loadBelow } = below;
  useEffect(() => {
    if (scrolledToDate.current === null || isFetchingPage) return;
    if (firstRenderedIndex === undefined || lastRenderedIndex === undefined) return;
    if (currentIndex < firstRenderedIndex || currentIndex > lastRenderedIndex) return;

    if (firstRenderedIndex === 0 && hasAbove) {
      loadAbove();
    } else if (lastRenderedIndex >= strips.length - 1 && hasBelow) {
      loadBelow();
    }
  }, [firstRenderedIndex, lastRenderedIndex, currentIndex, strips.length, hasAbove, hasBelow, isFetchingPage, loadAbove, loadBelow]);

  return { scrollContainerRef, virtualizer, virtualItems };
}
