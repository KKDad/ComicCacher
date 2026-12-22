'use client';

import { useMemo, useState } from 'react';
import type { CatalogEntry } from '@/types/sources';

/** Rows shown at once. Thumbnails are only asked for the rows on screen. */
export const PAGE_SIZE = 50;

export type CatalogFilterId = 'all' | 'configured' | 'not-configured' | 'removed';

function matchesFilter(entry: CatalogEntry, filter: CatalogFilterId): boolean {
  switch (filter) {
    case 'configured':
      return !!entry.comic;
    case 'not-configured':
      return !entry.comic && !entry.removedAt;
    case 'removed':
      return !!entry.removedAt;
    default:
      return true;
  }
}

function matchesSearch(entry: CatalogEntry, query: string): boolean {
  if (!query) return true;
  const q = query.toLowerCase();
  return [entry.name, entry.author, entry.identifier, entry.description, entry.comic?.name].some((v) => v?.toLowerCase().includes(q));
}

function matchesTag(entry: CatalogEntry, tag: string | null): boolean {
  return !tag || entry.tags.includes(tag);
}

/** A catalog's entries narrowed by status, genre and search, a page at a time. Changing a filter goes back to the first page. */
export function useCatalogFilter(entries: CatalogEntry[]) {
  const [filter, setFilter] = useState<CatalogFilterId>('all');
  const [query, setQuery] = useState('');
  const [tag, setTag] = useState<string | null>(null);
  const [page, setPage] = useState(0);

  const filtered = useMemo(
    () => entries.filter((e) => matchesFilter(e, filter) && matchesTag(e, tag) && matchesSearch(e, query.trim())),
    [entries, filter, tag, query],
  );
  const tags = useMemo(
    () => [...new Set(entries.flatMap((e) => e.tags))].sort((a, b) => a.localeCompare(b, undefined, { sensitivity: 'base' })),
    [entries],
  );
  const counts = useMemo(() => {
    const result: Record<CatalogFilterId, number> = { all: entries.length, configured: 0, 'not-configured': 0, removed: 0 };
    for (const e of entries) {
      if (matchesFilter(e, 'configured')) result.configured++;
      if (matchesFilter(e, 'not-configured')) result['not-configured']++;
      if (matchesFilter(e, 'removed')) result.removed++;
    }
    return result;
  }, [entries]);

  const pageCount = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE));
  const currentPage = Math.min(page, pageCount - 1);

  return {
    filter,
    query,
    tag,
    /** Every genre in the catalog. */
    tags,
    /** How many entries each status filter has. */
    counts,
    matchCount: filtered.length,
    pageCount,
    currentPage,
    visible: filtered.slice(currentPage * PAGE_SIZE, (currentPage + 1) * PAGE_SIZE),
    setPage,
    setFilter: (value: CatalogFilterId) => {
      setFilter(value);
      setPage(0);
    },
    setQuery: (value: string) => {
      setQuery(value);
      setPage(0);
    },
    setTag: (value: string | null) => {
      setTag(value);
      setPage(0);
    },
  };
}
