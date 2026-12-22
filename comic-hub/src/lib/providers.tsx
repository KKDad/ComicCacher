'use client';

import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { Toaster } from '@/components/ui/sonner';
import { ThemeSync } from '@/components/theme/theme-sync';
import { NavigationTracker } from '@/lib/navigation-history';
import { setStripWindowDefaults } from '@/lib/reader-window';

export function Providers({ children }: { children: ReactNode }) {
  const [queryClient] = useState(() => {
    const client = new QueryClient({
      defaultOptions: {
        queries: {
          staleTime: 60 * 1000, // 1 minute
          refetchOnWindowFocus: false,
        },
      },
    });
    setStripWindowDefaults(client);
    return client;
  });

  return (
    <QueryClientProvider client={queryClient}>
      <ThemeSync />
      <NavigationTracker />
      {children}
      <Toaster />
    </QueryClientProvider>
  );
}
