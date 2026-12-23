'use client';

import { Button } from '@/components/ui/button';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { LibraryBig } from 'lucide-react';
import { ReaderTopBar } from '@/components/reader/reader-top-bar';

interface DailyReaderHeaderProps {
  /** The comics on the page, in order. */
  comics: { id: number; name: string }[];
  onJumpToComic: (comicId: number) => void;
}

export function DailyReaderHeader({ comics, onJumpToComic }: DailyReaderHeaderProps) {
  return (
    <ReaderTopBar title="Daily Reader" backTo="/">
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button
            variant="outline"
            disabled={comics.length === 0}
            className="h-11 gap-2 rounded-full text-ink"
          >
            <LibraryBig className="h-5 w-5" />
            Comics
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="max-w-[calc(100vw-2rem)] min-w-56">
          {comics.map((comic) => (
            <DropdownMenuItem key={comic.id} onSelect={() => onJumpToComic(comic.id)} className="h-11">
              <span className="truncate">{comic.name}</span>
            </DropdownMenuItem>
          ))}
        </DropdownMenuContent>
      </DropdownMenu>
    </ReaderTopBar>
  );
}
