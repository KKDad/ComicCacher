'use client';

import { ReaderBar } from '@/components/reader/reader-bar';
import type { useGridReader } from '@/hooks/use-grid-reader';

interface GridReaderBarProps {
  reader: ReturnType<typeof useGridReader>;
  /** Phones: icon-only Previous and Next, and no keyboard shortcuts to show. */
  compact?: boolean;
}

/** The reader bar as the Daily Reader uses it: it steps by days. */
export function GridReaderBar({ reader, compact = false }: GridReaderBarProps) {
  return (
    <ReaderBar
      unit="day"
      compact={compact}
      date={reader.date}
      oldest={reader.oldest}
      newest={reader.today}
      canPrevious={reader.canGoPrevious}
      canNext={reader.canGoNext}
      onPrevious={reader.goToPreviousDate}
      onNext={reader.goToNextDate}
      onFirst={reader.goToOldest}
      onRandom={reader.goToRandom}
      onLatest={reader.goToToday}
      onSelectDate={reader.goToDate}
      isLoadingRandom={reader.isLoadingRandom}
      shortcuts={compact ? undefined : { first: 'Home', random: 'R', latest: 'End' }}
    />
  );
}
