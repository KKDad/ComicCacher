'use client';

import { Loader2 } from 'lucide-react';
import { ImageWithFallback } from '@/components/ui/image-with-fallback';
import { thumbnailInitials } from '@/lib/initials';
import { cn } from '@/lib/utils';

interface ComicThumbProps {
  name: string;
  src?: string | null;
  pending?: boolean;
  className?: string;
}

/** A small square picture of a comic: its avatar or catalog thumbnail, or its initials. */
export function ComicThumb({ name, src, pending = false, className }: ComicThumbProps) {
  return (
    <div className={cn('relative size-12 shrink-0 overflow-hidden rounded-md border bg-muted text-sm font-semibold', className)}>
      <ImageWithFallback src={src} alt="" fallbackText={thumbnailInitials(name)} sizes="48px" fit="contain" />
      {pending && (
        <span className="absolute bottom-0.5 right-0.5 rounded-full bg-background/80 p-0.5" title="Downloading picture">
          <Loader2 className="size-3 animate-spin text-muted-foreground" aria-hidden />
          <span className="sr-only">Downloading picture</span>
        </span>
      )}
    </div>
  );
}
