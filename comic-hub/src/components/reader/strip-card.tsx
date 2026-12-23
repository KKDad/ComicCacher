'use client';

import { forwardRef } from 'react';
import type { Strip } from '@/hooks/use-reader';
import { formatFullDate } from '@/lib/date-utils';
import { ExtraStripImages } from './extra-strip-images';
import { StripImage } from './strip-image';
import { StripText, stripAlt } from './strip-text';

interface StripCardProps {
  strip: Strip;
  comicName: string;
  /** Load this strip first: the one the reader opens on is the page's largest image. */
  priority?: boolean;
  /** Opens the strip fullscreen. */
  onOpen?: () => void;
}

export const StripCard = forwardRef<HTMLDivElement, StripCardProps>(
  function StripCard({ strip, comicName, priority = false, onOpen }, ref) {
    const formattedDate = formatFullDate(strip.date);

    if (!strip.available || !strip.imageUrl) {
      return (
        <div ref={ref} className="py-4">
          <p className="text-sm text-ink-subtle text-center py-8">
            No strip available for {formattedDate}
          </p>
        </div>
      );
    }

    const openButton = onOpen && (
      <button
        type="button"
        onClick={onOpen}
        aria-label={`View ${comicName}, ${formattedDate} fullscreen`}
        className="absolute inset-0 cursor-zoom-in focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary rounded-md"
      />
    );
    const stacked = strip.extraImages.length > 0;

    return (
      <div ref={ref} className="py-4">
        <h2 className="text-sm font-semibold text-ink-subtle mb-2">{formattedDate}</h2>
        {/* The strip sits on a paper mat so white strips don't merge into the page */}
        <div className="rounded-xl border border-border bg-strip-mat p-2 shadow-xs">
          {/* Several images are one strip: rounded and clicked as a whole */}
          <div className="relative overflow-hidden rounded-md">
            <StripImage
              src={strip.imageUrl}
              alt={stripAlt(comicName, formattedDate, strip.altText)}
              width={strip.width}
              height={strip.height}
              priority={priority}
            >
              {!stacked && openButton}
            </StripImage>
            <ExtraStripImages images={strip.extraImages} comicName={comicName} formattedDate={formattedDate} />
            {stacked && openButton}
          </div>
        </div>
        <StripText transcript={strip.transcript} altText={strip.altText} className="mt-2" />
      </div>
    );
  },
);
