'use client';

import { Button } from '@/components/ui/button';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { ArrowLeft, LibraryBig } from 'lucide-react';
import { useGoBack } from '@/lib/navigation-history';

interface GridHeaderProps {
  /** The comics on the page, in order. */
  comics: { id: number; name: string }[];
  onJumpToComic: (comicId: number) => void;
}

export function GridHeader({ comics, onJumpToComic }: GridHeaderProps) {
  const goBack = useGoBack('/');

  return (
    <header className="fixed top-0 left-0 right-0 z-sticky h-14 bg-canvas/90 backdrop-blur-sm border-b border-border flex items-center px-4 gap-3">
      <Button
        variant="ghost"
        size="icon"
        onClick={goBack}
        aria-label="Go back"
        className="h-11 w-11 text-ink-subtle hover:text-ink hover:bg-muted"
      >
        <ArrowLeft className="h-5 w-5" />
      </Button>

      <h1 className="font-heading text-lg font-bold text-ink truncate flex-1">Daily Reader</h1>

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
    </header>
  );
}
