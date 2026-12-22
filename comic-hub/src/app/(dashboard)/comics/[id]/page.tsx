import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { ArrowLeft, Calendar, User } from 'lucide-react';
import Image from 'next/image';
import Link from 'next/link';
import { formatFullDate, formatMediumDate, parseDate } from '@/lib/date-utils';
import { getComic } from '@/lib/server-queries';

/** Null for a bad id, an unknown comic or a failed lookup, which all show the same card. */
async function findComic(id: number) {
  if (Number.isNaN(id)) return null;
  try {
    return (await getComic(id)).comic;
  } catch {
    return null;
  }
}

export default async function ComicDetailPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const comicId = Number.parseInt(id, 10);
  const comic = await findComic(comicId);

  if (!comic) {
    return (
      <div className="space-y-6">
        <Card>
          <CardContent className="p-12 text-center">
            <p className="text-ink-subtle mb-4">Failed to load comic details</p>
            <Button asChild>
              <Link href="/comics">Browse comics</Link>
            </Button>
          </CardContent>
        </Card>
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-4">
        <Button asChild variant="ghost" size="icon">
          <Link href="/comics" aria-label="Back to comics list">
            <ArrowLeft className="h-5 w-5" />
          </Link>
        </Button>
        <h1 className="text-2xl font-bold text-ink">{comic.name}</h1>
      </div>

      <div className="grid md:grid-cols-2 gap-6">
        <Card>
          <CardContent className="p-6">
            <div className="relative aspect-square bg-canvas rounded-lg mb-4 overflow-hidden flex items-center justify-center">
              {comic.avatarUrl ? (
                <Image
                  src={comic.avatarUrl}
                  alt={comic.name}
                  fill
                  sizes="(max-width: 768px) 100vw, 50vw"
                  className="object-cover"
                />
              ) : (
                <div className="text-6xl font-bold text-ink-muted">
                  {comic.name[0]}
                </div>
              )}
            </div>
            <div className="space-y-2">
              {comic.author && (
                <div className="flex items-center gap-2 text-sm text-ink-subtle">
                  <User className="h-4 w-4" aria-hidden="true" />
                  <span>{comic.author}</span>
                </div>
              )}
              {comic.oldest && comic.newest && (
                <div className="flex items-center gap-2 text-sm text-ink-subtle">
                  <Calendar className="h-4 w-4" aria-hidden="true" />
                  <span>
                    {parseDate(comic.oldest).getFullYear()}–{parseDate(comic.newest).getFullYear()}
                  </span>
                </div>
              )}
            </div>
          </CardContent>
        </Card>

        <div className="space-y-6">
          <Card>
            <CardHeader>
              <CardTitle>About</CardTitle>
              <CardDescription>
                {comic.description || 'No description available'}
              </CardDescription>
            </CardHeader>
            <CardContent>
              <div className="space-y-2 text-sm">
                {comic.source && (
                  <div>
                    <span className="font-medium">Source:</span> {comic.source}
                  </div>
                )}
                {comic.oldest && (
                  <div>
                    <span className="font-medium">First strip:</span>{' '}
                    {formatMediumDate(comic.oldest)}
                  </div>
                )}
                {comic.newest && (
                  <div>
                    <span className="font-medium">Latest strip:</span>{' '}
                    {formatMediumDate(comic.newest)}
                  </div>
                )}
              </div>
            </CardContent>
          </Card>

          {comic.lastStrip && (
            <Card>
              <CardHeader>
                <CardTitle>Latest Strip</CardTitle>
                <CardDescription>
                  {formatFullDate(comic.lastStrip.date)}
                </CardDescription>
              </CardHeader>
              <CardContent>
                {comic.lastStrip.imageUrl && (
                  <Link
                    href={`/comics/${comicId}/read?date=${comic.lastStrip.date}`}
                    className="block bg-canvas rounded-lg overflow-hidden hover:opacity-90 transition-opacity"
                  >
                    <Image
                      src={comic.lastStrip.imageUrl}
                      alt={`${comic.name}, ${formatFullDate(comic.lastStrip.date)}`}
                      // A 3:1 box for strips without recorded dimensions; h-auto takes the real ratio once loaded
                      width={comic.lastStrip.width ?? 900}
                      height={comic.lastStrip.height ?? 300}
                      sizes="(max-width: 768px) 100vw, 50vw"
                      className="w-full h-auto object-contain"
                    />
                  </Link>
                )}
                <Button asChild className="w-full mt-4">
                  <Link href={`/comics/${comicId}/read?date=${comic.lastStrip.date}`}>Read latest strip</Link>
                </Button>
              </CardContent>
            </Card>
          )}
        </div>
      </div>
    </div>
  );
}
