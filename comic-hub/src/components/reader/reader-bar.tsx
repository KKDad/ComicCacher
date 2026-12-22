'use client';

import { ChevronLeft, ChevronRight, Ellipsis, Loader2, Shuffle, SkipBack, SkipForward } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuShortcut,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { DatePickerPopover } from './date-picker-popover';

/**
 * Bottom padding (px) a scrolling list needs so the floating bar never covers its last item:
 * the bar (66px), its offset from the bottom (20px) and some air.
 */
export const READER_BAR_CLEARANCE = 112;

interface ReaderBarProps {
  /** What one step moves by: a strip in the single-comic reader, a day in the Daily Reader. */
  unit: 'strip' | 'day';
  /** The date being read, or null while loading. */
  date: string | null;
  oldest: string | null;
  newest: string | null;
  /** Set for a single comic, so the calendar can grey out the days it has no strip. */
  comicId?: number;
  canPrevious: boolean;
  canNext: boolean;
  onPrevious: () => void;
  onNext: () => void;
  onFirst: () => void;
  onRandom: () => void;
  onLatest: () => void;
  onSelectDate: (date: string) => void;
  isLoadingRandom: boolean;
  /** Phones: Previous and Next show their icons only. */
  compact?: boolean;
  /** Keyboard shortcuts shown in the More menu, where there is a keyboard. */
  shortcuts?: { first: string; random: string; latest: string };
}

const stepButton = 'h-13 rounded-full text-base font-semibold text-ink hover:bg-muted';

/** The reader's floating bar: Previous, the date (opens a calendar), Next and a More menu. */
export function ReaderBar({
  unit,
  date,
  oldest,
  newest,
  comicId,
  canPrevious,
  canNext,
  onPrevious,
  onNext,
  onFirst,
  onRandom,
  onLatest,
  onSelectDate,
  isLoadingRandom,
  compact = false,
  shortcuts,
}: ReaderBarProps) {
  const items = [
    { label: `First ${unit}`, Icon: SkipBack, shortcut: shortcuts?.first, onSelect: onFirst, disabled: false },
    { label: `Random ${unit}`, Icon: Shuffle, shortcut: shortcuts?.random, onSelect: onRandom, disabled: isLoadingRandom },
    { label: `Latest ${unit}`, Icon: SkipForward, shortcut: shortcuts?.latest, onSelect: onLatest, disabled: false },
  ];

  return (
    // The wrapper spans the screen only to centre the bar, so it lets clicks through
    <div
      className="fixed inset-x-0 z-fixed flex justify-center pointer-events-none"
      style={{ bottom: 'calc(1.25rem + env(safe-area-inset-bottom))' }}
    >
      <nav
        aria-label="Reader navigation"
        className="pointer-events-auto flex items-center gap-1 rounded-full border border-border bg-surface p-1.5 shadow-xl"
      >
        <Button
          variant="ghost"
          onClick={onPrevious}
          disabled={!canPrevious}
          aria-label={`Previous ${unit}`}
          className={compact ? `${stepButton} w-14 px-0` : `${stepButton} gap-2 pl-3.5 pr-5`}
        >
          <ChevronLeft className="size-5" />
          {!compact && 'Previous'}
        </Button>

        <DatePickerPopover
          comicId={comicId}
          oldest={oldest}
          newest={newest}
          currentDate={date}
          onSelectDate={onSelectDate}
        />

        <Button
          variant="ghost"
          onClick={onNext}
          disabled={!canNext}
          aria-label={`Next ${unit}`}
          className={compact ? `${stepButton} w-14 px-0` : `${stepButton} gap-2 pl-5 pr-3.5`}
        >
          {!compact && 'Next'}
          <ChevronRight className="size-5" />
        </Button>

        <div className="h-7 w-px bg-border" aria-hidden="true" />

        <DropdownMenu>
          <DropdownMenuTrigger asChild>
            <Button
              variant="ghost"
              aria-label={`More: first, random, latest ${unit}`}
              className="h-13 w-13 rounded-full px-0 text-ink hover:bg-muted"
            >
              {isLoadingRandom ? <Loader2 className="size-5 animate-spin" /> : <Ellipsis className="size-5" />}
            </Button>
          </DropdownMenuTrigger>
          <DropdownMenuContent side="top" align="end" sideOffset={14} className="w-60 rounded-2xl bg-surface p-2">
            {items.map(({ label, Icon, shortcut, onSelect, disabled }) => (
              <DropdownMenuItem
                key={label}
                onSelect={onSelect}
                disabled={disabled}
                aria-keyshortcuts={shortcut}
                className="h-12 gap-3 rounded-xl px-3 text-base font-medium"
              >
                <Icon className="size-5" />
                {label}
                {shortcut && <DropdownMenuShortcut aria-hidden="true">{shortcut}</DropdownMenuShortcut>}
              </DropdownMenuItem>
            ))}
          </DropdownMenuContent>
        </DropdownMenu>
      </nav>
    </div>
  );
}
