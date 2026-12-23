'use client';

import { useCallback, useMemo } from 'react';
import { toast } from 'sonner';
import type { useReader } from '@/hooks/use-reader';
import { ReaderHeader } from './reader-header';
import { StripCard } from './strip-card';
import { StripSkeleton } from './strip-skeleton';
import { ReaderBar } from './reader-bar';
import { FavoriteButton } from './favorite-button';
import { Lightbox } from '@/components/daily-reader/lightbox';
import { useStripLightbox } from '@/hooks/use-strip-lightbox';
import { useStripScroller } from '@/hooks/use-strip-scroller';
import { useGoBack } from '@/lib/navigation-history';
import { useNewestFirst } from '@/hooks/use-newest-first';
import { useReaderKeys } from '@/hooks/use-reader-keys';

interface DesktopReaderProps {
  comicId: number;
  reader: ReturnType<typeof useReader>;
}

export function DesktopReader({ comicId, reader }: DesktopReaderProps) {
  const {
    strips,
    currentIndex,
    setCurrentIndex,
    comicName,
    oldest,
    newest,
    hasOlder,
    hasNewer,
    isLoading,
    isFetchingOlder,
    isFetchingNewer,
    loadOlder,
    loadNewer,
    goToDate,
    goToFirst,
    goToLast,
    goToRandom,
    goOlder,
    goNewer,
    isLoadingRandom,
  } = reader;

  const goBack = useGoBack('/comics');

  // The reader keeps strips oldest to newest. With "Newest first" the list shows them
  // reversed, so list positions (virtualizer indexes, top and bottom) map through toList.
  const newestFirst = useNewestFirst();
  const listStrips = useMemo(() => (newestFirst ? strips.toReversed() : strips), [strips, newestFirst]);
  // Converts between reader and list indexes (the mapping is its own inverse)
  const toList = useCallback(
    (index: number) => (newestFirst ? strips.length - 1 - index : index),
    [newestFirst, strips.length],
  );
  const currentListIndex = toList(currentIndex);

  const lightbox = useStripLightbox(strips, comicName, setCurrentIndex);
  const { openAt: openFullscreen, isOpen: isLightboxOpen } = lightbox;

  const handleGoToFirst = useCallback(() => {
    const result = goToFirst();
    if (result === 'already') toast.info('Already at the first strip');
  }, [goToFirst]);

  const handleGoToLast = useCallback(() => {
    const result = goToLast();
    if (result === 'already') toast.info('Already at the latest strip');
  }, [goToLast]);

  const currentDate = strips[currentIndex]?.date ?? null;
  const showListIndex = useCallback((index: number) => setCurrentIndex(toList(index)), [setCurrentIndex, toList]);
  // The top edge loads older strips, or newer ones with "Newest first"
  const older = { hasMore: hasOlder, load: loadOlder };
  const newer = { hasMore: hasNewer, load: loadNewer };
  const { scrollContainerRef, virtualizer, virtualItems } = useStripScroller({
    strips: listStrips,
    currentIndex: currentListIndex,
    onScrolledTo: showListIndex,
    above: newestFirst ? newer : older,
    below: newestFirst ? older : newer,
    isFetchingPage: isFetchingOlder || isFetchingNewer,
  });

  const canGoOlder = currentIndex > 0 || hasOlder;
  const canGoNewer = currentIndex < strips.length - 1 || hasNewer;

  // Keyboard navigation. Left is older and right is newer. Home/End and J/K move to the top/bottom of the list and down/up it,
  // so they follow the scroll order.
  const goToTop = newestFirst ? handleGoToLast : handleGoToFirst;
  const goToBottom = newestFirst ? handleGoToFirst : handleGoToLast;
  const goDown = newestFirst ? goOlder : goNewer;
  const goUp = newestFirst ? goNewer : goOlder;
  const keys = useMemo(
    () => ({
      Home: goToTop,
      End: goToBottom,
      r: goToRandom,
      ArrowLeft: goOlder,
      ArrowRight: goNewer,
      j: goDown,
      k: goUp,
      f: () => openFullscreen(currentDate ?? undefined),
      Escape: goBack,
    }),
    [goToTop, goToBottom, goToRandom, goOlder, goNewer, goDown, goUp, openFullscreen, currentDate, goBack],
  );
  // The lightbox handles its own keys while it's open
  useReaderKeys(keys, !isLightboxOpen);

  return (
    <div ref={scrollContainerRef} tabIndex={-1} className="h-dvh overflow-y-auto bg-canvas outline-none">
      <ReaderHeader
        comicName={comicName}
        onFullscreen={lightbox.canOpen ? () => openFullscreen(currentDate ?? undefined) : undefined}
        favoriteButton={<FavoriteButton comicId={comicId} comicName={comicName} />}
      />

      <main className="px-4">
        <div className="max-w-3xl mx-auto">
          {isLoading ? (
            <div className="space-y-6 py-4 pt-18">
              <StripSkeleton className="bg-card rounded-lg p-4" />
              <StripSkeleton className="bg-card rounded-lg p-4" />
              <StripSkeleton className="bg-card rounded-lg p-4" />
            </div>
          ) : (
            <div
              style={{
                height: virtualizer.getTotalSize(),
                position: 'relative',
                width: '100%',
              }}
            >
              {virtualItems.map((virtualItem) => (
                <div
                  key={listStrips[virtualItem.index].date}
                  data-index={virtualItem.index}
                  ref={virtualizer.measureElement}
                  style={{
                    position: 'absolute',
                    top: 0,
                    left: 0,
                    width: '100%',
                    transform: `translateY(${virtualItem.start}px)`,
                  }}
                >
                  <StripCard
                    strip={listStrips[virtualItem.index]}
                    comicName={comicName}
                    priority={virtualItem.index === currentListIndex}
                    onOpen={() => openFullscreen(listStrips[virtualItem.index].date)}
                  />
                </div>
              ))}
            </div>
          )}
        </div>
      </main>

      <ReaderBar
        unit="strip"
        comicId={comicId}
        date={currentDate}
        oldest={oldest}
        newest={newest}
        canPrevious={canGoOlder}
        canNext={canGoNewer}
        onPrevious={goOlder}
        onNext={goNewer}
        onFirst={handleGoToFirst}
        onRandom={goToRandom}
        onLatest={handleGoToLast}
        onSelectDate={goToDate}
        isLoadingRandom={isLoadingRandom}
        // Home and End follow the scroll order, so they swap with "Newest first"
        shortcuts={{ first: newestFirst ? 'End' : 'Home', random: 'R', latest: newestFirst ? 'Home' : 'End' }}
      />

      {lightbox.isOpen && (
        <Lightbox
          items={lightbox.items}
          currentIndex={lightbox.currentIndex}
          onClose={lightbox.close}
          onNext={lightbox.next}
          onPrevious={lightbox.previous}
        />
      )}
    </div>
  );
}
