'use client';

import { useEffect, useMemo, useRef } from 'react';
import { useVirtualizer } from '@tanstack/react-virtual';
import { GridHeader } from './grid-header';
import { GridReaderBar } from './grid-reader-bar';
import { GridStripCard } from './grid-strip-card';
import { Lightbox } from './lightbox';
import { TodayEmptyState } from './today-empty-state';
import { StripSkeleton } from '@/components/reader/strip-skeleton';
import { useLightbox } from '@/hooks/use-lightbox';
import { hasStripImage, toLightboxItems, type useGridReader } from '@/hooks/use-grid-reader';
import { useGoBack } from '@/lib/navigation-history';
import { isKeyHandledElsewhere } from '@/lib/reader-keys';
import { READER_BAR_CLEARANCE } from '@/components/reader/reader-bar';

const HEADER_HEIGHT = 56;
const CARD_PADDING = 80; // avatar row + transcript toggle + card margins
const FALLBACK_ASPECT = 3;
const MAX_CONTENT_WIDTH = 768;

interface DesktopGridReaderProps {
  reader: ReturnType<typeof useGridReader>;
}

export function DesktopGridReader({ reader }: DesktopGridReaderProps) {
  const { date, comics, isLoading, goToNextDate, goToPreviousDate, goToToday, goToOldest, goToRandom, goToRandomOfComic } =
    reader;
  const goBack = useGoBack('/');
  // The full-screen view steps through the comics that have an image
  const viewable = useMemo(() => comics.filter(hasStripImage), [comics]);
  const lightbox = useLightbox(viewable.length);
  const isLightboxOpen = lightbox.isOpen;

  const scrollContainerRef = useRef<HTMLDivElement>(null);

  // TanStack Virtual returns functions the React Compiler can't memoize safely, so it skips this component
  // eslint-disable-next-line react-hooks/incompatible-library -- no compiler-compatible virtualizer API yet
  const virtualizer = useVirtualizer({
    count: comics.length,
    getScrollElement: () => scrollContainerRef.current,
    estimateSize: (index) => {
      const strip = comics[index]?.strip;
      if (strip?.width && strip.height) {
        const contentWidth = Math.min(MAX_CONTENT_WIDTH, window.innerWidth - 32);
        return (contentWidth * strip.height) / strip.width + CARD_PADDING;
      }
      return MAX_CONTENT_WIDTH / FALLBACK_ASPECT + CARD_PADDING;
    },
    overscan: 3,
    paddingStart: HEADER_HEIGHT,
    paddingEnd: READER_BAR_CLEARANCE,
    // Jumping to a comic stops below the fixed header
    scrollPaddingStart: HEADER_HEIGHT,
  });

  // Keyboard navigation (bubble phase — lightbox captures first if open)
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      // The lightbox handles its own keys while it's open
      if (isLightboxOpen || isKeyHandledElsewhere(e)) return;

      switch (e.key) {
        case 'ArrowLeft':
          e.preventDefault();
          goToPreviousDate();
          break;
        case 'ArrowRight':
          e.preventDefault();
          goToNextDate();
          break;
        case 'Home':
          e.preventDefault();
          goToOldest();
          break;
        case 'End':
          e.preventDefault();
          goToToday();
          break;
        case 'r':
        case 'R':
          e.preventDefault();
          goToRandom();
          break;
        case 'Escape':
          e.preventDefault();
          goBack();
          break;
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [goToPreviousDate, goToNextDate, goToToday, goToOldest, goToRandom, goBack, isLightboxOpen]);

  // Scroll to top when date changes
  useEffect(() => {
    scrollContainerRef.current?.scrollTo({ top: 0 });
  }, [date]);

  return (
    <div ref={scrollContainerRef} className="h-dvh overflow-y-auto bg-canvas">
      <GridHeader
        comics={comics}
        onJumpToComic={(id) => virtualizer.scrollToIndex(comics.findIndex((c) => c.id === id), { align: 'start' })}
      />

      <main className="px-4">
        <div className="max-w-3xl mx-auto">
          {isLoading ? (
            <div className="space-y-6 py-4 pt-18">
              <StripSkeleton className="bg-card rounded-lg p-4" />
              <StripSkeleton className="bg-card rounded-lg p-4" />
              <StripSkeleton className="bg-card rounded-lg p-4" />
            </div>
          ) : comics.length === 0 ? (
            <TodayEmptyState />
          ) : (
            <div
              style={{
                height: virtualizer.getTotalSize(),
                position: 'relative',
                width: '100%',
              }}
            >
              {virtualizer.getVirtualItems().map((virtualItem) => {
                const comic = comics[virtualItem.index];
                return (
                  <div
                    key={comic.id}
                    data-index={virtualItem.index}
                    ref={virtualizer.measureElement}
                    style={{
                      position: 'absolute',
                      top: 0,
                      left: 0,
                      width: '100%',
                      transform: `translateY(${virtualItem.start}px)`,
                    }}
                    className="py-2"
                  >
                    <GridStripCard
                      comic={comic}
                      date={date}
                      onImageClick={() => lightbox.open(viewable.indexOf(comic))}
                      onRandom={goToRandomOfComic}
                    />
                  </div>
                );
              })}
            </div>
          )}
        </div>
      </main>

      <GridReaderBar reader={reader} />

      {lightbox.isOpen && (
        <Lightbox
          items={toLightboxItems(viewable)}
          currentIndex={lightbox.currentIndex}
          onClose={lightbox.close}
          onNext={lightbox.next}
          onPrevious={lightbox.previous}
        />
      )}
    </div>
  );
}
