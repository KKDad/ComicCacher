'use client';

import { Card } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';
import { ComicMetricsTable } from '@/components/metrics/comic-metrics-table';
import { mergeComicMetrics } from '@/components/metrics/comic-metrics';
import { BarChart3, Database, Image, MousePointerClick } from 'lucide-react';
import { useGetCombinedMetricsQuery } from '@/generated/graphql';
import { formatTimeAgo } from '@/lib/date-utils';
import { formatBytes } from '@/lib/format';

export default function MetricsPage() {
  const { data, isLoading, error } = useGetCombinedMetricsQuery();

  if (isLoading) {
    return (
      <div className="space-y-6">
        <Skeleton className="h-8 w-40" />
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
          {[...Array(4)].map((_, i) => (
            <Card key={i} className="p-6">
              <Skeleton className="h-4 w-24 mb-2" />
              <Skeleton className="h-8 w-32" />
            </Card>
          ))}
        </div>
        <Skeleton className="h-64 w-full" />
        <Skeleton className="h-64 w-full" />
      </div>
    );
  }

  if (error) {
    return (
      <div className="flex flex-col items-center justify-center py-20 text-center">
        <h2 className="text-xl font-semibold text-destructive">Failed to load metrics</h2>
        <p className="mt-2 text-muted-foreground">
          {error instanceof Error ? error.message : 'An unexpected error occurred.'}
        </p>
      </div>
    );
  }

  const metrics = data?.combinedMetrics;

  if (!metrics || (!metrics.storage && !metrics.access)) {
    return (
      <div className="space-y-6">
        <h1 className="text-3xl font-bold text-ink">Metrics</h1>
        <Card className="border-dashed">
          <div className="flex flex-col items-center justify-center p-12 text-center">
            <BarChart3 className="h-12 w-12 text-ink-muted mb-4" />
            <p className="text-ink-subtle mb-2">No metrics available</p>
            <p className="text-sm text-ink-muted">
              Metrics will appear once comics have been cached and accessed
            </p>
          </div>
        </Card>
      </div>
    );
  }

  const storage = metrics.storage;
  const access = metrics.access;

  const totalImages = storage?.comics?.reduce((sum, c) => sum + c.imageCount, 0) ?? 0;

  const rows = mergeComicMetrics(storage?.comics ?? [], access?.comics ?? []);

  const summaryCards = [
    { label: 'Total Storage', value: formatBytes(storage?.totalBytes ?? 0), icon: Database },
    { label: 'Comics Tracked', value: String(storage?.comicCount ?? 0), icon: BarChart3 },
    { label: 'Total Images', value: totalImages.toLocaleString(), icon: Image },
    { label: 'Total Accesses', value: (access?.totalAccesses ?? 0).toLocaleString(), icon: MousePointerClick },
  ];

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-3xl font-bold text-ink">Metrics</h1>
        {metrics.lastUpdated && (
          <p className="text-ink-subtle mt-1">
            Last updated {formatTimeAgo(metrics.lastUpdated)}
          </p>
        )}
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        {summaryCards.map((card) => {
          const Icon = card.icon;
          return (
            <Card key={card.label} className="p-6">
              <div className="flex items-center gap-2 text-ink-subtle text-sm">
                <Icon className="h-4 w-4" />
                {card.label}
              </div>
              <p className="mt-2 text-2xl font-bold text-ink">{card.value}</p>
            </Card>
          );
        })}
      </div>

      {rows.length > 0 && <ComicMetricsTable rows={rows} />}
    </div>
  );
}
