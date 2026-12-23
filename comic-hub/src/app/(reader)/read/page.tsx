'use client';

import { useSearchParams } from 'next/navigation';
import { DailyReader } from '@/components/daily-reader/daily-reader';

export default function DailyReaderPage() {
  const searchParams = useSearchParams();
  const dateParam = searchParams.get('date') ?? undefined;

  return <DailyReader initialDate={dateParam} />;
}
