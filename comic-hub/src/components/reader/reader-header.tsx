'use client';

import { Button } from '@/components/ui/button';
import { Maximize2 } from 'lucide-react';
import { ReaderTopBar } from './reader-top-bar';

interface ReaderHeaderProps {
  comicName: string;
  onFullscreen?: () => void;
  favoriteButton?: React.ReactNode;
}

export function ReaderHeader({ comicName, onFullscreen, favoriteButton }: ReaderHeaderProps) {
  return (
    <ReaderTopBar title={comicName} backTo="/comics">
      {onFullscreen && (
        <Button
          variant="ghost"
          size="icon"
          onClick={onFullscreen}
          aria-label="Fullscreen"
          aria-keyshortcuts="F"
          title="Fullscreen (F)"
          className="h-11 w-11 text-ink-subtle hover:text-ink hover:bg-muted"
        >
          <Maximize2 className="h-5 w-5" />
        </Button>
      )}
      {favoriteButton}
    </ReaderTopBar>
  );
}
