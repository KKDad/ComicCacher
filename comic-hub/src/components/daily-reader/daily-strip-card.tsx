'use client';

import Image from 'next/image';
import Link from 'next/link';
import { MoreVertical, Shuffle, ExternalLink, Info } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { ExtraStripImages } from '@/components/reader/extra-strip-images';
import { StripImage } from '@/components/reader/strip-image';
import { StripText, stripAlt } from '@/components/reader/strip-text';
import { formatFullDate } from '@/lib/date-utils';
import { useUser } from '@/contexts/user-context';
import { isAdmin } from '@/lib/roles';
import type { DailyComic } from '@/hooks/use-daily-reader';

interface DailyStripCardProps {
  comic: DailyComic;
  date: string;
  onImageClick: () => void;
  onRandom?: (comicId: number) => void;
}

export function DailyStripCard({ comic, date, onImageClick, onRandom }: DailyStripCardProps) {
  const user = useUser();
  const admin = user ? isAdmin(user.roles) : false;

  const strip = comic.strip;
  const formattedDate = formatFullDate(date);
  const hasStrip = strip?.available && strip.imageUrl;

  return (
    <div className="bg-card rounded-xl border border-border overflow-hidden shadow-xs">
      {/* Header: avatar + name + hamburger */}
      <div className="flex items-center gap-3 px-4 py-3">
        {comic.avatarUrl ? (
          <Image
            src={comic.avatarUrl}
            alt=""
            width={32}
            height={32}
            className="h-8 w-8 rounded-full object-cover shrink-0"
          />
        ) : (
          <div className="h-8 w-8 rounded-full bg-muted shrink-0" />
        )}
        <h2 className="font-sans font-medium text-sm text-ink truncate flex-1">{comic.name}</h2>
        <DropdownMenu>
          <DropdownMenuTrigger asChild>
            <Button variant="ghost" size="icon" className="h-8 w-8 shrink-0" aria-label={`${comic.name} actions`}>
              <MoreVertical className="h-4 w-4" />
            </Button>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="end" className="z-popover">
            {onRandom && (
              <DropdownMenuItem onClick={() => onRandom(comic.id)}>
                <Shuffle className="h-4 w-4 mr-2" />
                Random
              </DropdownMenuItem>
            )}
            <DropdownMenuItem asChild>
              <Link href={`/comics/${comic.id}/read?date=${date}`}>
                <ExternalLink className="h-4 w-4 mr-2" />
                Open standalone
              </Link>
            </DropdownMenuItem>
            <DropdownMenuItem asChild>
              <Link href={`/comics/${comic.id}`}>
                <Info className="h-4 w-4 mr-2" />
                About
              </Link>
            </DropdownMenuItem>
            {admin && (
              <>
                <DropdownMenuSeparator />
                <DropdownMenuItem asChild>
                  <Link href="/metrics">Statistics</Link>
                </DropdownMenuItem>
                <DropdownMenuItem asChild>
                  <Link href="/batch-jobs">Batch refresh</Link>
                </DropdownMenuItem>
              </>
            )}
          </DropdownMenuContent>
        </DropdownMenu>
      </div>

      {/* Strip image */}
      {hasStrip ? (
        <button
          type="button"
          className="w-full cursor-zoom-in"
          onClick={onImageClick}
          aria-label={`View ${comic.name} fullscreen`}
        >
          {/* Keyed by image, so one date's load state or failure doesn't carry to the next */}
          <StripImage
            key={strip.imageUrl}
            src={strip.imageUrl!}
            alt={stripAlt(comic.name, formattedDate, strip.altText)}
            width={strip.width}
            height={strip.height}
          />
          <ExtraStripImages images={strip.extraImages} comicName={comic.name} formattedDate={formattedDate} />
        </button>
      ) : (
        <div className="flex items-center justify-center py-8 text-sm text-ink-subtle">
          No strip available for {formattedDate}
        </div>
      )}

      {/* Alt text and transcript */}
      {(strip?.transcript || strip?.altText) && (
        // Keyed by date so a toggle left open doesn't give away the next date's text
        <StripText key={strip.date} transcript={strip.transcript} altText={strip.altText} className="px-4 py-2 border-t border-border" />
      )}
    </div>
  );
}
