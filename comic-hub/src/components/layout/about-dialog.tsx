'use client';

import type { RefObject } from 'react';
import { Copy, ExternalLink } from 'lucide-react';
import { toast } from 'sonner';
import { ComicsHubMark } from '@/components/brand/comics-hub-mark';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Skeleton } from '@/components/ui/skeleton';
import { useGetApiBuildInfoQuery } from '@/generated/graphql';
import { REPO_URL, buildDetailsText, buildRows, uiBuildInfo, type BuildInfo } from '@/lib/build-info';

interface AboutDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** Focused when the dialog closes: the menu item that opened it is gone by then. */
  returnFocusRef: RefObject<HTMLElement | null>;
}

/** Which builds of Comics Hub and the API are running. They're deployed separately, so each has its own section. */
export function AboutDialog({ open, onOpenChange, returnFocusRef }: AboutDialogProps) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent
        className="max-h-[calc(100dvh-2rem)] w-[calc(100%-2rem)] max-w-md overflow-y-auto"
        onCloseAutoFocus={(event) => {
          event.preventDefault();
          returnFocusRef.current?.focus();
        }}
      >
        <DialogHeader className="flex-row items-center gap-3 text-left">
          <ComicsHubMark className="size-12" />
          <div className="space-y-1.5">
            <DialogTitle>About Comics Hub</DialogTitle>
            <DialogDescription>Your daily comics, in one place.</DialogDescription>
          </div>
        </DialogHeader>
        <AboutDetails />
      </DialogContent>
    </Dialog>
  );
}

// Mounted only while the dialog is open, so the API is asked each time it opens and not before
function AboutDetails() {
  const { data, isLoading } = useGetApiBuildInfoQuery(undefined, { staleTime: 0 });
  const api = data?.health.buildInfo;

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(buildDetailsText(uiBuildInfo, api));
      toast.success('Build details copied');
    } catch {
      toast.error("Couldn't copy the build details");
    }
  };

  return (
    <>
      <BuildSection id="about-ui" title="Comics Hub">
        <BuildList info={uiBuildInfo} />
      </BuildSection>
      <BuildSection id="about-api" title="API">
        {isLoading ? (
          <div role="status" aria-label="Loading API build" className="space-y-2">
            <Skeleton className="h-4 w-32" />
            <Skeleton className="h-4 w-52" />
            <Skeleton className="h-4 w-36" />
          </div>
        ) : api ? (
          <BuildList info={api} />
        ) : (
          <p className="text-sm text-ink-subtle">Couldn&apos;t reach the API.</p>
        )}
      </BuildSection>
      <DialogFooter className="flex-row items-center justify-between sm:justify-between">
        <a href={REPO_URL} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 text-sm hover:underline">
          GitHub <ExternalLink className="size-3.5" aria-hidden="true" />
        </a>
        <Button variant="outline" size="sm" onClick={copy} disabled={isLoading}>
          <Copy aria-hidden="true" /> Copy details
        </Button>
      </DialogFooter>
    </>
  );
}

function BuildSection({ id, title, children }: { id: string; title: string; children: React.ReactNode }) {
  return (
    <section aria-labelledby={id} className="border-t border-border pt-4">
      <h3 id={id} className="mb-2 font-sans text-xs font-semibold uppercase tracking-wider text-ink-subtle">
        {title}
      </h3>
      {children}
    </section>
  );
}

function BuildList({ info }: { info: BuildInfo }) {
  return (
    <dl className="grid grid-cols-[5rem_minmax(0,1fr)] gap-y-1.5 text-sm">
      {buildRows(info).map(({ label, value, href }) => (
        <div key={label} className="contents">
          <dt className="text-ink-subtle">{label}</dt>
          <dd className="break-words">
            {href ? (
              <a href={href} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 font-mono hover:underline">
                {value} <ExternalLink className="size-3.5" aria-hidden="true" />
              </a>
            ) : (
              value
            )}
          </dd>
        </div>
      ))}
    </dl>
  );
}
