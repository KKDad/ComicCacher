'use client';

import { useCallback, useEffect, useMemo, useRef } from 'react';
import { useLightbox } from './use-lightbox';
import type { Strip } from './use-reader';

/**
 * The desktop reader's fullscreen view: steps through the strips that have an image, and closing it moves the reader to the
 * strip it ended on.
 */
export function useStripLightbox(strips: Strip[], comicName: string, setCurrentIndex: (index: number) => void) {
  const viewable = useMemo(() => strips.filter((s) => s.available && s.imageUrl), [strips]);
  const items = useMemo(
    () => viewable.map((s) => ({ title: comicName, date: s.date, imageUrl: s.imageUrl, width: s.width, height: s.height, altText: s.altText, extraImages: s.extraImages })),
    [viewable, comicName],
  );
  const lightbox = useLightbox(viewable.length);
  const { open, isOpen } = lightbox;

  /** Opens on the strip of this date; does nothing if it has no image. */
  const openAt = useCallback(
    (date: string | undefined) => {
      const idx = viewable.findIndex((s) => s.date === date);
      if (idx >= 0) open(idx);
    },
    [viewable, open],
  );

  // However it's closed: button, backdrop or Escape
  const currentDate = viewable[lightbox.currentIndex]?.date;
  const wasOpen = useRef(false);
  useEffect(() => {
    if (wasOpen.current && !isOpen) {
      const idx = strips.findIndex((s) => s.date === currentDate);
      if (idx >= 0) setCurrentIndex(idx);
    }
    wasOpen.current = isOpen;
  }, [isOpen, currentDate, strips, setCurrentIndex]);

  return { ...lightbox, items, canOpen: viewable.length > 0, openAt };
}
