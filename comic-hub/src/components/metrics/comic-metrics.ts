import type { GetCombinedMetricsQuery } from '@/generated/graphql';

type CombinedMetrics = NonNullable<GetCombinedMetricsQuery['combinedMetrics']>;
type StorageRow = NonNullable<NonNullable<CombinedMetrics['storage']>['comics']>[number];
type AccessRow = NonNullable<NonNullable<CombinedMetrics['access']>['comics']>[number];

/** A comic's storage and access metrics together. */
export interface ComicMetrics {
  comicId: number | null;
  source: string | null;
  comicName: string;
  imageCount: number;
  totalBytes: number;
  accessCount: number;
  averageAccessTimeMs: number | null;
  lastAccessed: string | null;
}

/** A name without case, spaces or punctuation, so "MotherGoose&Grimm" and "Mother Goose & Grimm" meet. */
export function normalizeComicName(name: string): string {
  return name.toLowerCase().replace(/[^a-z0-9]/g, '');
}

/**
 * Joins the storage and access rows by comic id. The API joins the two by directory name and fills in the comic's id; a row
 * without one (a comic no longer configured, or an older API) falls back to its normalized name.
 */
export function mergeComicMetrics(storage: StorageRow[], access: AccessRow[]): ComicMetrics[] {
  const rows: ComicMetrics[] = [];
  const byId = new Map<number, ComicMetrics>();
  const byName = new Map<string, ComicMetrics>();

  function rowFor(c: StorageRow | AccessRow): ComicMetrics {
    const nameKey = normalizeComicName(c.comicName);
    let row = (c.comicId != null ? byId.get(c.comicId) : undefined) ?? byName.get(nameKey);
    if (!row) {
      row = {
        comicId: null,
        source: null,
        comicName: c.comicName,
        imageCount: 0,
        totalBytes: 0,
        accessCount: 0,
        averageAccessTimeMs: null,
        lastAccessed: null,
      };
      rows.push(row);
    } else if (c.comicName.includes(' ') && !row.comicName.includes(' ')) {
      // Prefer the display name with spaces over the directory name
      row.comicName = c.comicName;
    }
    if (c.comicId != null && row.comicId == null) {
      row.comicId = c.comicId;
      byId.set(c.comicId, row);
    }
    row.source ??= c.source;
    byName.set(nameKey, row);
    return row;
  }

  // Older snapshots can hold one comic under both names, so add rows together rather than replace them
  for (const c of storage) {
    const row = rowFor(c);
    row.imageCount += c.imageCount;
    row.totalBytes += c.totalBytes;
  }

  for (const c of access) {
    const row = rowFor(c);
    if (c.accessCount > 0 && c.averageAccessTimeMs != null) {
      const total = (row.averageAccessTimeMs ?? 0) * row.accessCount + c.averageAccessTimeMs * c.accessCount;
      row.averageAccessTimeMs = total / (row.accessCount + c.accessCount);
    }
    row.accessCount += c.accessCount;
    if (c.lastAccessed && (!row.lastAccessed || new Date(c.lastAccessed) > new Date(row.lastAccessed))) {
      row.lastAccessed = c.lastAccessed;
    }
  }

  return rows;
}
