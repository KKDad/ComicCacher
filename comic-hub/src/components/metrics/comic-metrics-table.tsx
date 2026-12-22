'use client';

import { useState } from 'react';
import Link from 'next/link';
import { ArrowUpDown } from 'lucide-react';
import { Card } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { formatTimeAgo } from '@/lib/date-utils';
import { formatBytes } from '@/lib/format';
import { compareNames } from '@/lib/sort';
import { normalizeComicName, type ComicMetrics } from './comic-metrics';

type SortDir = 'asc' | 'desc';
type SortKey = 'comicName' | 'imageCount' | 'totalBytes' | 'accessCount' | 'averageAccessTimeMs';

const ALL_SOURCES = '__all__';

/** One row per comic, which the reader can sort, search and narrow to a source. */
export function ComicMetricsTable({ rows }: { rows: ComicMetrics[] }) {
  const [sortKey, setSortKey] = useState<SortKey>('totalBytes');
  const [sortDir, setSortDir] = useState<SortDir>('desc');
  const [query, setQuery] = useState('');
  const [source, setSource] = useState<string | null>(null);

  function toggleSort(key: SortKey) {
    if (sortKey === key) {
      setSortDir((d) => (d === 'asc' ? 'desc' : 'asc'));
    } else {
      setSortKey(key);
      setSortDir('desc');
    }
  }

  // Match the name as typed, or without spaces and punctuation ("mothergoose" finds "Mother Goose & Grimm")
  const search = query.trim().toLowerCase();
  const matches = (name: string) =>
    !search || name.toLowerCase().includes(search) || normalizeComicName(name).includes(normalizeComicName(search));
  const sources = [...new Set(rows.map((r) => r.source).filter((s): s is string => s != null))].sort();
  const combinedComics = rows
    .filter((c) => matches(c.comicName) && (source == null || c.source === source))
    .sort((a, b) => {
      const dir = sortDir === 'asc' ? 1 : -1;
      if (sortKey === 'comicName') return dir * compareNames(a.comicName, b.comicName);
      return dir * ((a[sortKey] ?? 0) - (b[sortKey] ?? 0));
    });

  return (
    <Card>
      <div className="flex flex-col gap-3 p-6 pb-4 sm:flex-row sm:items-center sm:justify-between">
        <h2 className="text-lg font-semibold text-ink">Metrics by Comic</h2>
        <div className="flex flex-col gap-2 sm:flex-row sm:items-center">
          {sources.length > 1 && (
            <Select value={source ?? ALL_SOURCES} onValueChange={(value) => setSource(value === ALL_SOURCES ? null : value)}>
              <SelectTrigger aria-label="Source" className="sm:w-44">
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                <SelectItem value={ALL_SOURCES}>Every source</SelectItem>
                {sources.map((s) => (
                  <SelectItem key={s} value={s}>
                    {s}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          )}
          <Input
            type="search"
            placeholder="Search comics"
            aria-label="Search comics"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            className="sm:max-w-64"
          />
        </div>
      </div>
      {combinedComics.length === 0 ? (
        <p className="border-t border-border p-8 text-center text-ink-subtle">No comics match.</p>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead>
              <tr className="border-t border-border text-left text-ink-subtle">
                <th className="px-6 py-3 font-medium">
                  <button className="inline-flex items-center gap-1" onClick={() => toggleSort('comicName')}>
                    Comic <ArrowUpDown className="h-3 w-3" />
                  </button>
                </th>
                <th className="px-6 py-3 font-medium text-right">
                  <button className="inline-flex items-center gap-1 ml-auto" onClick={() => toggleSort('imageCount')}>
                    Images <ArrowUpDown className="h-3 w-3" />
                  </button>
                </th>
                <th className="px-6 py-3 font-medium text-right">
                  <button className="inline-flex items-center gap-1 ml-auto" onClick={() => toggleSort('totalBytes')}>
                    Storage <ArrowUpDown className="h-3 w-3" />
                  </button>
                </th>
                <th className="px-6 py-3 font-medium text-right">Avg Size</th>
                <th className="px-6 py-3 font-medium text-right">
                  <button className="inline-flex items-center gap-1 ml-auto" onClick={() => toggleSort('accessCount')}>
                    Accesses <ArrowUpDown className="h-3 w-3" />
                  </button>
                </th>
                <th className="px-6 py-3 font-medium text-right">
                  <button className="inline-flex items-center gap-1 ml-auto" onClick={() => toggleSort('averageAccessTimeMs')}>
                    Avg Response <ArrowUpDown className="h-3 w-3" />
                  </button>
                </th>
                <th className="px-6 py-3 font-medium text-right">Last Accessed</th>
              </tr>
            </thead>
            <tbody>
              {combinedComics.map((comic) => (
                <tr key={comic.comicId ?? comic.comicName} className="border-t border-border hover:bg-surface-muted">
                  <td className="px-6 py-3 text-ink">
                    {comic.comicId != null ? (
                      <Link href={`/comics/${comic.comicId}/read`} className="hover:underline">
                        {comic.comicName}
                      </Link>
                    ) : (
                      comic.comicName
                    )}
                  </td>
                  <td className="px-6 py-3 text-right text-ink-subtle">{comic.imageCount.toLocaleString()}</td>
                  <td className="px-6 py-3 text-right text-ink-subtle">{formatBytes(comic.totalBytes)}</td>
                  <td className="px-6 py-3 text-right text-ink-subtle">
                    {comic.imageCount > 0 ? formatBytes(comic.totalBytes / comic.imageCount) : '—'}
                  </td>
                  <td className="px-6 py-3 text-right text-ink-subtle">{comic.accessCount > 0 ? comic.accessCount.toLocaleString() : '—'}</td>
                  <td className="px-6 py-3 text-right text-ink-subtle">
                    {comic.averageAccessTimeMs != null ? `${comic.averageAccessTimeMs.toFixed(1)} ms` : '—'}
                  </td>
                  <td className="px-6 py-3 text-right text-ink-subtle">
                    {comic.lastAccessed ? formatTimeAgo(comic.lastAccessed) : '—'}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  );
}
