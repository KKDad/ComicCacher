'use client';

import { useMemo } from 'react';
import { DailyReaderHeader } from './daily-reader-header';
import { DailyReaderBar } from './daily-reader-bar';
import { DailyStripCard } from './daily-strip-card';
import { Lightbox } from './lightbox';
import { TodayEmptyState } from './today-empty-state';
import { StripSkeleton } from '@/components/reader/strip-skeleton';
import { useLightbox } from '@/hooks/use-lightbox';
import { useSwipe } from '@/hooks/use-swipe';
import { hasStripImage, toLightboxItems, type useDailyReader } from '@/hooks/use-daily-reader';

interface MobileDailyReaderProps {
  reader: ReturnType<typeof useDailyReader>;
}

export function MobileDailyReader({ reader }: MobileDailyReaderProps) {
  const { date, comics, isLoading, goToNextDate, goToPreviousDate, goToRandomOfComic } = reader;
  // The full-screen view steps through the comics that have an image
  const viewable = useMemo(() => comics.filter(hasStripImage), [comics]);
  const lightbox = useLightbox(viewable.length);

  // Like turning pages: a finger moving right goes back a day
  const swipeHandlers = useSwipe({
    onSwipeLeft: goToNextDate,
    onSwipeRight: goToPreviousDate,
  });

  const jumpToComic = (id: number) => document.getElementById(`comic-${id}`)?.scrollIntoView({ block: 'start' });

  return (
    <div className="h-dvh overflow-y-auto bg-canvas">
      <DailyReaderHeader comics={comics} onJumpToComic={jumpToComic} />

      {/* Swipes are read here only, so ones on the bar, its popups or the full-screen view don't change the day */}
      <main
        className="min-h-full px-3 pt-16 pb-[calc(7rem+env(safe-area-inset-bottom))] space-y-3"
        {...swipeHandlers}
      >
        {isLoading ? (
          <div className="space-y-4">
            <StripSkeleton className="bg-card rounded-lg p-4" />
            <StripSkeleton className="bg-card rounded-lg p-4" />
          </div>
        ) : comics.length === 0 ? (
          <TodayEmptyState />
        ) : (
          comics.map((comic) => (
            <div key={comic.id} id={`comic-${comic.id}`} className="scroll-mt-16">
              <DailyStripCard
                comic={comic}
                date={date}
                onImageClick={() => lightbox.open(viewable.indexOf(comic))}
                onRandom={goToRandomOfComic}
              />
            </div>
          ))
        )}
      </main>

      <DailyReaderBar reader={reader} compact />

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
