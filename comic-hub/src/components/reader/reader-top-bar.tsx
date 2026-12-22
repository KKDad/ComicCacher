'use client';

import type { ReactNode } from 'react';
import { ArrowLeft } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { useGoBack } from '@/lib/navigation-history';

interface ReaderTopBarProps {
  title: string;
  /** Where the back button goes when there's no earlier page in the app. */
  backTo: string;
  /** The reader's own buttons, at the right. */
  children?: ReactNode;
}

/** The bar fixed to the top of the scrolling readers: back, the title, and the reader's buttons. */
export function ReaderTopBar({ title, backTo, children }: ReaderTopBarProps) {
  const goBack = useGoBack(backTo);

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

      <h1 className="font-heading text-lg font-bold text-ink truncate flex-1">{title}</h1>

      {children}
    </header>
  );
}
