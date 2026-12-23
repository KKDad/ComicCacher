import { headers } from 'next/headers';
import { redirect } from 'next/navigation';
import { HydrationBoundary } from '@tanstack/react-query';
import { getCurrentUser } from '@/lib/auth/session';
import { PATHNAME_HEADER } from '@/lib/auth/constants';
import { loginPath } from '@/lib/safe-redirect';
import { prefetchPreferences } from '@/lib/server-queries';
import { DashboardShell } from '@/components/layout/dashboard-shell';
import { UserProvider } from '@/contexts/user-context';
import { PreferencesSync } from '@/components/theme/preferences-sync';

export default async function DashboardLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  const [user, preferences] = await Promise.all([getCurrentUser(), prefetchPreferences()]);

  if (!user) {
    redirect(loginPath((await headers()).get(PATHNAME_HEADER)));
  }

  return (
    <UserProvider user={user}>
      {/* Outside the pages' own boundaries: PreferencesSync reads the preferences too */}
      <HydrationBoundary state={preferences}>
        <PreferencesSync />
        <DashboardShell>{children}</DashboardShell>
      </HydrationBoundary>
    </UserProvider>
  );
}
