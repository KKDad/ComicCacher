'use client';

import { useResponsiveNav } from '@/hooks/use-responsive-nav';
import { useDailyReader } from '@/hooks/use-daily-reader';
import { DesktopDailyReader } from './desktop-daily-reader';
import { MobileDailyReader } from './mobile-daily-reader';
import { StripSkeleton } from '@/components/reader/strip-skeleton';

interface DailyReaderProps {
  initialDate?: string;
}

export function DailyReader({ initialDate }: DailyReaderProps) {
  const { layout } = useResponsiveNav();
  const isMobile = layout === 'mobile';

  const reader = useDailyReader({ initialDate });

  // Until the browser reports its width, show a skeleton rather than guess a layout
  if (layout === null) {
    return (
      <div className="min-h-dvh bg-canvas px-4 pt-18 space-y-6" aria-busy="true">
        <StripSkeleton className="max-w-3xl mx-auto bg-card rounded-lg p-4" />
        <StripSkeleton className="max-w-3xl mx-auto bg-card rounded-lg p-4" />
      </div>
    );
  }

  if (isMobile) {
    return <MobileDailyReader reader={reader} />;
  }

  return <DesktopDailyReader reader={reader} />;
}
