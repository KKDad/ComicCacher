'use client';

import { useState } from 'react';
import { Calendar } from '@/components/ui/calendar';
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover';
import { Button } from '@/components/ui/button';
import { CalendarDays } from 'lucide-react';
import { useMissingDates } from '@/hooks/use-missing-dates';
import { formatPickerDate, parseDate, todayIsoDate, toIsoDate } from '@/lib/date-utils';

interface DatePickerPopoverProps {
  /** Set to also grey out the days this comic has no strip. */
  comicId?: number;
  oldest: string | null;
  newest: string | null;
  currentDate: string | null;
  onSelectDate: (date: string) => void;
}

/** The reader bar's date button and the calendar it opens. */
export function DatePickerPopover({
  comicId,
  oldest,
  newest,
  currentDate,
  onSelectDate,
}: DatePickerPopoverProps) {
  const [open, setOpen] = useState(false);
  // The month on show; unset until the reader moves off the one holding the current strip
  const [chosenMonth, setChosenMonth] = useState<Date>();

  const selectedDate = currentDate ? parseDate(currentDate) : undefined;
  const fromDate = oldest ? parseDate(oldest) : undefined;
  // Never past today, whatever the newest date says
  const today = todayIsoDate();
  const toDate = parseDate(newest && newest < today ? newest : today);
  const month = chosenMonth ?? selectedDate ?? toDate;

  const missing = useMissingDates({ comicId: open ? comicId : undefined, month, oldest, newest });

  const handleOpenChange = (next: boolean) => {
    setOpen(next);
    setChosenMonth(undefined);
  };

  const handleSelect = (date: Date | undefined) => {
    if (!date) return;

    onSelectDate(toIsoDate(date));
    handleOpenChange(false);
  };

  const label = currentDate ? formatPickerDate(currentDate) : 'Date';

  return (
    <Popover open={open} onOpenChange={handleOpenChange}>
      <PopoverTrigger asChild>
        <Button
          aria-label={`Pick a date: ${label}`}
          className="h-13 min-w-40 gap-2.5 rounded-full px-5 text-base font-bold sm:min-w-47"
        >
          <CalendarDays className="size-5" />
          {label}
        </Button>
      </PopoverTrigger>
      <PopoverContent
        side="top"
        align="center"
        sideOffset={14}
        className="w-auto rounded-2xl border-border bg-surface p-1"
      >
        <Calendar
          mode="single"
          captionLayout="dropdown"
          selected={selectedDate}
          // Choosing the selected day again closes the calendar rather than clearing it
          required
          onSelect={handleSelect}
          month={month}
          onMonthChange={setChosenMonth}
          startMonth={fromDate}
          endMonth={toDate}
          disabled={[
            ...(fromDate ? [{ before: fromDate }] : []),
            { after: toDate },
            ...missing,
          ]}
          className="text-ink [--cell-size:--spacing(10)]"
        />
      </PopoverContent>
    </Popover>
  );
}
