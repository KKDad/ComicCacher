'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import Image from 'next/image';
import type { useReader } from '@/hooks/use-reader';
import { useSwipe } from '@/hooks/use-swipe';
import { usePinchZoom } from '@/hooks/use-pinch-zoom';
import { Button } from '@/components/ui/button';
import { ArrowLeft, Maximize2, Minimize2 } from 'lucide-react';
import { ExtraStripImages } from './extra-strip-images';
import { ReaderBar } from './reader-bar';
import { FavoriteButton } from './favorite-button';
import { StripSkeleton } from './strip-skeleton';
import { ReadingListDrawer } from './reading-list-drawer';
import { InstallHint } from './install-hint';
import { StripText, stripAlt } from './strip-text';
import { formatMediumDate } from '@/lib/date-utils';
import { useGoBack } from '@/lib/navigation-history';
import { useLandscapeFullscreen } from '@/hooks/use-landscape-fullscreen';

/** Duration (ms) for the swipe transition animation. */
const SWIPE_TRANSITION_MS = 200;
/** Duration (ms) for the rubber-band bounce snap-back. */
const BOUNCE_SNAP_MS = 100;
/** How long (ms) the controls stay up when the reader first opens. */
const INITIAL_CONTROLS_MS = 3000;

interface MobileReaderProps {
  comicId: number;
  reader: ReturnType<typeof useReader>;
}

export function MobileReader({ comicId, reader }: MobileReaderProps) {
  const goBack = useGoBack('/comics');
  const {
    strips,
    currentIndex,
    comicName,
    oldest,
    newest,
    hasOlder,
    hasNewer,
    isLoading,
    goToDate,
    goToFirst,
    goToLast,
    goToRandom,
    goNewer,
    goOlder,
    isLoadingRandom,
  } = reader;

  // Start with controls showing so readers learn they exist, then get out of the way.
  const [controlsVisible, setControlsVisible] = useState(true);
  const [translateX, setTranslateX] = useState(0);
  const [isAnimating, setIsAnimating] = useState(false);
  const hideTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const { state: zoomState, handlers: zoomHandlers, isZoomed, resetZoom } = usePinchZoom();

  const currentStrip = strips[currentIndex] ?? null;

  // Several images: too tall for one screen, so the strip scrolls instead of being fitted to it
  const stacked = (currentStrip?.extraImages.length ?? 0) > 0;
  const contentRef = useRef<HTMLDivElement>(null);

  const formattedDate = currentStrip ? formatMediumDate(currentStrip.date) : '';

  // Auto-hide controls after navigation
  const hideControlsAfterNav = useCallback(() => {
    if (hideTimerRef.current) clearTimeout(hideTimerRef.current);
    setControlsVisible(false);
  }, []);

  const atOldest = currentIndex === 0 && !hasOlder;
  const atNewest = currentIndex >= strips.length - 1 && !hasNewer;

  /** Animates the strip off in `direction` (px sign) and runs `go`, or bounces at the end. */
  const swipeTo = useCallback(
    (direction: -1 | 1, atEnd: boolean, go: () => void) => {
      if (atEnd) {
        // Rubber-band bounce
        setTranslateX(direction * 30);
        setIsAnimating(true);
        setTimeout(() => {
          setTranslateX(0);
          setTimeout(() => setIsAnimating(false), SWIPE_TRANSITION_MS);
        }, BOUNCE_SNAP_MS);
        return;
      }
      // Animate out then navigate
      setTranslateX(direction * 100);
      setIsAnimating(true);
      setTimeout(() => {
        go();
        setTranslateX(0);
        setIsAnimating(false);
        hideControlsAfterNav();
      }, SWIPE_TRANSITION_MS);
    },
    [hideControlsAfterNav],
  );

  // Like turning pages: a finger moving right brings in the older strip, left the newer
  const swipeHandlers = useSwipe({
    onSwipeRight: isZoomed ? undefined : () => swipeTo(1, atOldest, goOlder),
    onSwipeLeft: isZoomed ? undefined : () => swipeTo(-1, atNewest, goNewer),
    threshold: 50,
  });

  // Merge swipe + zoom touch handlers
  const mergedTouchHandlers = {
    onTouchStart: (e: React.TouchEvent) => {
      if (e.touches.length >= 2) {
        zoomHandlers.onTouchStart(e);
      } else {
        swipeHandlers.onTouchStart(e);
        zoomHandlers.onTouchStart(e);
      }
    },
    onTouchMove: (e: React.TouchEvent) => {
      if (e.touches.length >= 2 || isZoomed) {
        zoomHandlers.onTouchMove(e);
      } else {
        swipeHandlers.onTouchMove(e);
      }
    },
    onTouchEnd: (e: React.TouchEvent) => {
      swipeHandlers.onTouchEnd(e);
      zoomHandlers.onTouchEnd(e);
    },
  };

  const { supported: fullscreenSupported, isFullscreen, landscape, toggle: toggleFullscreen, retryPending: retryFullscreen } =
    useLandscapeFullscreen();

  const handleFullscreenButton = useCallback(() => {
    toggleFullscreen();
    hideControlsAfterNav();
  }, [toggleFullscreen, hideControlsAfterNav]);

  // Using the controls stops the opening timer from hiding them mid-use
  const keepControls = useCallback(() => {
    if (hideTimerRef.current) clearTimeout(hideTimerRef.current);
  }, []);

  const toggleControls = useCallback(() => {
    if (isZoomed || retryFullscreen()) return;
    if (hideTimerRef.current) clearTimeout(hideTimerRef.current);
    setControlsVisible((v) => !v);
  }, [isZoomed, retryFullscreen]);

  useEffect(() => {
    hideTimerRef.current = setTimeout(() => setControlsVisible(false), INITIAL_CONTROLS_MS);
    return () => {
      if (hideTimerRef.current) clearTimeout(hideTimerRef.current);
    };
  }, []);

  // A new strip starts unzoomed, at its top
  useEffect(() => {
    resetZoom();
    if (contentRef.current) contentRef.current.scrollTop = 0;
  }, [currentIndex, resetZoom]);

  // Dismiss controls on Escape
  useEffect(() => {
    const handleKey = (e: KeyboardEvent) => {
      // The calendar and menu mark the Escape that closes them; that one leaves the controls up
      if (e.key === 'Escape' && !e.defaultPrevented && controlsVisible) {
        setControlsVisible(false);
      }
    };
    window.addEventListener('keydown', handleKey);
    return () => window.removeEventListener('keydown', handleKey);
  }, [controlsVisible]);

  const zoomStyle = {
    transform: `scale(${zoomState.scale}) translate(${zoomState.translateX / zoomState.scale}px, ${zoomState.translateY / zoomState.scale}px)`,
    transformOrigin: `${zoomState.originX}% ${zoomState.originY}%`,
    transition: isZoomed ? 'none' : 'transform 200ms ease-out',
  };

  return (
    <div
      className="fixed inset-0 bg-canvas flex flex-col overflow-hidden"
      style={{
        paddingTop: 'env(safe-area-inset-top)',
        paddingBottom: 'env(safe-area-inset-bottom)',
      }}
    >
      {/* Content area with swipe */}
      <div
        // The top padding starts a stack below the top bar; anything else is centred between the bars.
        // The bottom padding keeps the strip and its text clear of the reader bar. A sideways
        // phone is short, so there it applies only while the bar shows.
        ref={contentRef}
        className={`flex-1 flex justify-center px-2 relative ${stacked ? 'items-start pt-12' : 'items-center'} ${stacked && !isZoomed ? 'overflow-x-hidden overflow-y-auto' : 'overflow-hidden'} ${!landscape || controlsVisible ? 'pb-24' : ''}`}
        onClick={toggleControls}
        {...(stacked ? {} : mergedTouchHandlers)}
      >
        {isLoading ? (
          <StripSkeleton className="w-full" />
        ) : (
          <div
            className="w-full flex flex-col items-center"
            style={{
              transform: `translateX(${translateX}px)`,
              transition: isAnimating ? 'transform 200ms ease-out' : 'none',
            }}
          >
            {currentStrip?.imageUrl && currentStrip.available ? (
              <>
                {/* Zooming needs a stack's own position, so it takes the touches itself */}
                <div className="w-full" style={zoomStyle} {...(stacked ? mergedTouchHandlers : {})}>
                  <Image
                    src={currentStrip.imageUrl}
                    alt={stripAlt(comicName, formattedDate, currentStrip.altText)}
                    // A 3:1 box for strips without recorded dimensions; h-auto takes the real ratio once loaded
                    width={currentStrip.width ?? 900}
                    height={currentStrip.height ?? 300}
                    sizes="100vw"
                    loading="eager"
                    className={`w-full h-auto object-contain ${stacked ? '' : 'max-h-[65dvh]'}`}
                  />
                  <ExtraStripImages images={currentStrip.extraImages} comicName={comicName} formattedDate={formattedDate} />
                </div>
                <p className="text-sm text-ink-subtle mt-3" aria-live="polite">{formattedDate}</p>
                {/* Keyed by date so a toggle left open doesn't give away the next strip's text */}
                <StripText
                  key={currentStrip.date}
                  transcript={currentStrip.transcript}
                  altText={currentStrip.altText}
                  className="mt-1 w-full max-h-[20vh] overflow-y-auto text-center"
                />
              </>
            ) : (
              <p className="text-sm text-ink-subtle">
                {currentStrip ? 'No strip available for this date' : 'No strips loaded'}
              </p>
            )}
          </div>
        )}
      </div>

      {/* Controls overlay — inert while hidden so invisible buttons can't take taps or focus */}
      <div
        inert={!controlsVisible}
        onPointerDown={keepControls}
        onFocus={keepControls}
        className={`absolute inset-0 pointer-events-none transition-opacity duration-200 ${controlsVisible ? 'opacity-100' : 'opacity-0'}`}
      >
        {/* Top bar */}
        <div
          className="absolute top-0 left-0 right-0 z-modal bg-chrome/95 backdrop-blur-sm border-b border-border flex items-center px-3 h-12 pointer-events-auto"
          style={{ paddingTop: 'env(safe-area-inset-top)' }}
        >
          <Button
            variant="ghost"
            size="icon"
            onClick={goBack}
            aria-label="Go back"
            className="text-ink-subtle hover:text-ink hover:bg-muted"
          >
            <ArrowLeft className="h-5 w-5" />
          </Button>
          <span className="text-sm font-medium text-ink truncate ml-2 flex-1">
            {comicName}
          </span>
          {fullscreenSupported && (
            <Button
              variant="ghost"
              size="icon"
              onClick={handleFullscreenButton}
              aria-label={isFullscreen ? 'Exit full screen' : 'Full screen'}
              aria-pressed={isFullscreen}
              className="text-ink-subtle hover:text-ink hover:bg-muted"
            >
              {isFullscreen ? <Minimize2 className="h-5 w-5" /> : <Maximize2 className="h-5 w-5" />}
            </Button>
          )}
          <FavoriteButton comicId={comicId} comicName={comicName} />
          <ReadingListDrawer comicId={comicId} />
        </div>

        <div className="pointer-events-auto">
          <ReaderBar
            unit="strip"
            compact
            comicId={comicId}
            date={currentStrip?.date ?? null}
            oldest={oldest}
            newest={newest}
            canPrevious={!atOldest}
            canNext={!atNewest}
            onPrevious={goOlder}
            onNext={goNewer}
            onFirst={goToFirst}
            onRandom={goToRandom}
            onLatest={goToLast}
            onSelectDate={goToDate}
            isLoadingRandom={isLoadingRandom}
          />
        </div>
      </div>

      <InstallHint fullscreenSupported={fullscreenSupported} />
    </div>
  );
}
