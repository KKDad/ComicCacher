'use client';

import { Button } from '@/components/ui/button';
import { ArrowLeft, Maximize2 } from 'lucide-react';
import { useGoBack } from '@/lib/navigation-history';

interface ReaderHeaderProps {
  comicName: string;
  onFullscreen?: () => void;
  favoriteButton?: React.ReactNode;
}

export function ReaderHeader({ comicName, onFullscreen, favoriteButton }: ReaderHeaderProps) {
  const goBack = useGoBack('/comics');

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

      <h1 className="font-heading text-lg font-bold text-ink truncate flex-1">
        {comicName}
      </h1>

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
    </header>
  );
}
