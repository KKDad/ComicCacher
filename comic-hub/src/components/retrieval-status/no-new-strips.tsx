import Link from 'next/link';
import { TriangleAlert } from 'lucide-react';
import { Card } from '@/components/ui/card';
import { formatMediumDate } from '@/lib/date-utils';
import { byOldestNewest, type ComicHealth } from './health';

/**
 * The comics that have gone without a new strip on disk for too long. It goes by the files, so it also catches a download that
 * reports success and saves nothing. Nothing is shown when every comic is getting strips.
 */
export function NoNewStrips({ comics }: { comics: ComicHealth[] }) {
  const overdue = comics.filter((c) => c.noNewStrips).toSorted(byOldestNewest);
  if (overdue.length === 0) return null;

  return (
    <Card className="border-error p-6" role="region" aria-labelledby="no-new-strips">
      <h2 id="no-new-strips" className="flex items-center gap-2 text-lg font-semibold text-ink">
        <TriangleAlert className="h-5 w-5 text-error" aria-hidden="true" />
        No new strips ({overdue.length})
      </h2>
      <p className="text-sm text-ink-subtle">Judged by the strips on disk, whatever the downloads reported.</p>
      <ul className="mt-4 grid gap-x-6 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
        {overdue.map((comic) => (
          <li key={comic.comicId} className="text-sm">
            <Link href={`/comics/${comic.comicId}`} className="font-medium text-ink hover:underline">
              {comic.comicName}
            </Link>
            <p className="text-ink-subtle">
              {comic.newest ? `Newest strip ${formatMediumDate(comic.newest)}` : 'No strip on disk'}
              {comic.source && ` · ${comic.source}`}
            </p>
          </li>
        ))}
      </ul>
    </Card>
  );
}
