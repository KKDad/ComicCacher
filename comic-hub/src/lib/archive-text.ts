import type { ComicArchive } from '@/types/sources';

type ArchiveProgress = Pick<ComicArchive, 'status' | 'stripsLeft' | 'stripsGivenUp'>;

function strips(count: number): string {
  return `${count.toLocaleString('en')} ${count === 1 ? 'strip' : 'strips'}`;
}

function skippedText(count: number): string {
  return count > 0 ? ` · ${strips(count)} skipped` : '';
}

/** How far a comic's full archive is, e.g. "Full archive: 3,120 strips left · 2 strips skipped". Null when it isn't wanted. */
export function describeArchive(archive: ArchiveProgress): string | null {
  const skipped = skippedText(archive.stripsGivenUp);
  switch (archive.status) {
    case 'OFF':
      return null;
    case 'COMPLETE':
      return `Full archive complete${skipped}`;
    case 'IN_PROGRESS':
      return archive.stripsLeft == null ? 'Full archive: waiting to learn where the comic starts' : `Full archive: ${strips(archive.stripsLeft)} left${skipped}`;
  }
}

/** The same for all of a source's comics whose full archive is wanted. Null when there are none. */
export function describeArchives(archives: ArchiveProgress[]): string | null {
  if (archives.length === 0) return null;
  const sum = (count: (archive: ArchiveProgress) => number) => archives.reduce((total, archive) => total + count(archive), 0);
  const known = archives.filter((archive) => archive.stripsLeft != null);
  return describeArchive({
    status: archives.every((archive) => archive.status === 'COMPLETE') ? 'COMPLETE' : 'IN_PROGRESS',
    stripsLeft: known.length > 0 ? sum((archive) => archive.stripsLeft ?? 0) : null,
    stripsGivenUp: sum((archive) => archive.stripsGivenUp),
  });
}
