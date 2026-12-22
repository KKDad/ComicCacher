'use client';

import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import type { CatalogFilterId, useCatalogFilter } from '@/hooks/use-catalog-filter';
import { cn } from '@/lib/utils';

const FILTERS: { id: CatalogFilterId; label: string }[] = [
  { id: 'all', label: 'All' },
  { id: 'configured', label: 'Configured' },
  { id: 'not-configured', label: 'Not configured' },
  { id: 'removed', label: 'No longer listed' },
];

/** The tag filter's value for "every genre"; Radix Select has no empty value. */
const ALL_TAGS = '__all__';

/** The catalog's status, genre and search filters. */
export function CatalogFilterBar({ catalog }: { catalog: ReturnType<typeof useCatalogFilter> }) {
  const { filter, setFilter, counts, tag, setTag, tags, query, setQuery } = catalog;

  return (
    <div className="flex flex-col gap-3 border-b p-4 sm:flex-row sm:items-center sm:justify-between">
      <div role="group" aria-label="Show" className="flex flex-wrap gap-2">
        {FILTERS.map((f) => (
          <button
            key={f.id}
            type="button"
            aria-pressed={filter === f.id}
            onClick={() => setFilter(f.id)}
            className={cn(
              'rounded-full border px-3 py-1 text-sm',
              filter === f.id ? 'border-primary bg-primary text-primary-foreground' : 'hover:bg-accent',
            )}
          >
            {f.label} <span className="opacity-75">{counts[f.id]}</span>
          </button>
        ))}
      </div>
      <div className="flex flex-col gap-2 sm:flex-row sm:items-center">
        {tags.length > 0 && (
          <Select value={tag ?? ALL_TAGS} onValueChange={(value) => setTag(value === ALL_TAGS ? null : value)}>
            <SelectTrigger aria-label="Genre" className="sm:w-44">
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              <SelectItem value={ALL_TAGS}>Every genre</SelectItem>
              {tags.map((t) => (
                <SelectItem key={t} value={t}>
                  {t}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
        )}
        <Input
          type="search"
          placeholder="Search name, author, slug or description"
          aria-label="Search the catalog"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          className="sm:max-w-64"
        />
      </div>
    </div>
  );
}
