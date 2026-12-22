'use client';

import { useState, type ReactNode } from 'react';
import Image from 'next/image';
import { BrokenIllustration } from '@/components/illustrations';
import { cn } from '@/lib/utils';
import { StripSkeleton } from './strip-skeleton';
import { STRIP_SIZES } from './strip-sizes';

interface StripImageProps {
  src: string;
  alt: string;
  width: number | null;
  height: number | null;
  /** Load this strip first: the one the reader opens on is the page's largest image. */
  priority?: boolean;
  className?: string;
  /** Laid over the strip, unless it fails to load. */
  children?: ReactNode;
}

/** A strip in a box of its own proportions: a skeleton while it loads, a drawing if it can't. */
export function StripImage({ src, alt, width, height, priority = false, className, children }: StripImageProps) {
  const [loaded, setLoaded] = useState(false);
  const [failed, setFailed] = useState(false);
  const sized = width && height;

  return (
    <div
      className={cn('relative overflow-hidden', !sized && 'aspect-[3/1]', className)}
      style={sized ? { aspectRatio: `${width}/${height}` } : undefined}
    >
      {/* Skeleton stays behind image to prevent layout shift */}
      <div className={`absolute inset-0 transition-opacity duration-300 ${loaded ? 'opacity-0' : 'opacity-100'}`}>
        <StripSkeleton />
      </div>
      {failed ? (
        <div className="absolute inset-0 bg-card flex flex-col items-center justify-center gap-1 p-2">
          <BrokenIllustration className="h-3/5 max-h-28 w-auto" />
          <p className="text-sm text-ink-subtle">This strip didn&rsquo;t load</p>
        </div>
      ) : (
        <>
          <Image
            src={src}
            alt={alt}
            fill
            sizes={STRIP_SIZES}
            loading={priority ? 'eager' : 'lazy'}
            fetchPriority={priority ? 'high' : 'auto'}
            className={`strip-image object-contain transition-opacity duration-300 ${loaded ? 'opacity-100' : 'opacity-0'}`}
            onLoad={() => setLoaded(true)}
            onError={() => setFailed(true)}
          />
          {children}
        </>
      )}
    </div>
  );
}
