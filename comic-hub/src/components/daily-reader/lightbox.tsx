'use client';

import { useCallback } from 'react';
import Image from 'next/image';
import { Dialog as DialogPrimitive } from 'radix-ui';
import { ChevronLeft, ChevronRight, X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { usePinchZoom } from '@/hooks/use-pinch-zoom';
import { formatFullDate } from '@/lib/date-utils';
import type { ExtraImage } from '@/components/reader/extra-strip-images';
import { extraStripAlt, stripAlt } from '@/components/reader/strip-text';

// Strips without recorded dimensions reserve a typical 3:1 box until the image loads
const FALLBACK_WIDTH = 900;
const FALLBACK_HEIGHT = 300;

/** One strip the lightbox can show: the comic's name, the strip date, its image and the source's alt text. */
export interface LightboxItem {
  title: string;
  date: string;
  imageUrl: string | null;
  width: number | null;
  height: number | null;
  altText?: string | null;
  /** The images of a strip that has more than one, after the first. */
  extraImages: ExtraImage[];
}

interface LightboxProps {
  items: LightboxItem[];
  currentIndex: number;
  onClose: () => void;
  onNext: () => void;
  onPrevious: () => void;
}

export function Lightbox({ items, currentIndex, onClose, onNext, onPrevious }: LightboxProps) {
  const item = items[currentIndex];
  const { state: zoom, handlers: zoomHandlers, isZoomed, resetZoom } = usePinchZoom();

  const handleBackdropClick = useCallback(
    (e: React.MouseEvent) => {
      if (e.target === e.currentTarget) {
        if (isZoomed) {
          resetZoom();
        } else {
          onClose();
        }
      }
    },
    [isZoomed, resetZoom, onClose],
  );

  if (!item?.imageUrl) return null;

  const formattedDate = formatFullDate(item.date);
  // Several images are too tall for one screen, so they scroll at their own size
  const stacked = item.extraImages.length > 0;
  const hasPrevious = currentIndex > 0;
  const hasNext = currentIndex < items.length - 1;

  // Radix Dialog supplies the focus trap, focus return and aria wiring. The
  // content fills the screen, so a click on its empty area is the backdrop click.
  return (
    <DialogPrimitive.Root open onOpenChange={(open) => { if (!open) onClose(); }}>
      <DialogPrimitive.Portal>
        {/* Opaque: the header of the page behind would show through the title */}
        <DialogPrimitive.Overlay className="fixed inset-0 z-modal-backdrop bg-black" />
        <DialogPrimitive.Content
          className="fixed inset-0 z-modal flex items-center justify-center outline-none"
          onClick={handleBackdropClick}
          aria-describedby={undefined}
        >
          {/* Strip image (first, so the controls below paint over it). Keyed by image, so the next strip starts at its top */}
          <div
            key={item.imageUrl}
            className={stacked
              ? `absolute inset-0 flex items-start justify-center py-16 outline-none ${isZoomed ? 'overflow-hidden' : 'overflow-x-hidden overflow-y-auto'}`
              : 'contents'}
            // Scrolls with the keyboard too
            tabIndex={stacked ? 0 : undefined}
            onClick={stacked ? handleBackdropClick : undefined}
          >
            <div
              className={stacked ? 'max-w-[90vw] flex flex-col items-center' : 'max-w-[90vw] max-h-[85vh]'}
              {...zoomHandlers}
              style={{
                transform: `scale(${zoom.scale}) translate(${zoom.translateX / zoom.scale}px, ${zoom.translateY / zoom.scale}px)`,
                transformOrigin: `${zoom.originX}% ${zoom.originY}%`,
                transition: isZoomed ? 'none' : 'transform 200ms ease-out',
              }}
            >
              <Image
                src={item.imageUrl}
                alt={stripAlt(item.title, formattedDate, item.altText)}
                width={item.width ?? FALLBACK_WIDTH}
                height={item.height ?? FALLBACK_HEIGHT}
                sizes="90vw"
                className={`w-auto h-auto max-w-full object-contain select-none ${stacked ? '' : 'max-h-[85vh]'}`}
                draggable={false}
              />
              {item.extraImages.map((image, i) => (
                <Image
                  key={image.url}
                  src={image.url}
                  alt={extraStripAlt(item.title, formattedDate, i, item.extraImages.length, image.altText)}
                  width={image.width ?? FALLBACK_WIDTH}
                  height={image.height ?? FALLBACK_HEIGHT}
                  sizes="90vw"
                  className="w-auto h-auto max-w-full select-none"
                  draggable={false}
                />
              ))}
            </div>
          </div>

          <DialogPrimitive.Title className="absolute top-4 left-4 font-sans text-white/80 text-sm font-medium">
            {item.title}
          </DialogPrimitive.Title>

          <Button
            variant="ghost"
            size="icon"
            onClick={onClose}
            className="absolute top-4 right-4 text-white/70 hover:text-white hover:bg-white/10"
            aria-label="Close lightbox"
          >
            <X className="h-6 w-6" />
          </Button>

          {hasPrevious && (
            <Button
              variant="ghost"
              size="icon"
              onClick={onPrevious}
              className="absolute left-4 top-1/2 -translate-y-1/2 h-16 w-12 text-white/70 hover:text-white hover:bg-white/10"
              aria-label="Previous strip"
            >
              <ChevronLeft className="h-8 w-8" />
            </Button>
          )}

          {hasNext && (
            <Button
              variant="ghost"
              size="icon"
              onClick={onNext}
              className="absolute right-4 top-1/2 -translate-y-1/2 h-16 w-12 text-white/70 hover:text-white hover:bg-white/10"
              aria-label="Next strip"
            >
              <ChevronRight className="h-8 w-8" />
            </Button>
          )}
        </DialogPrimitive.Content>
      </DialogPrimitive.Portal>
    </DialogPrimitive.Root>
  );
}
