import { formatDateTime } from '@/lib/date-utils';

export const REPO_URL = 'https://github.com/KKDad/ComicCacher';

/** What a build knows about itself. The API sends null for a value it doesn't have, and "unknown" for Git values outside a checkout. */
export interface BuildInfo {
  version?: string | null;
  buildTime?: string | null;
  gitCommit?: string | null;
  gitBranch?: string | null;
}

/**
 * Comics Hub's own build, set by the Dockerfile. Next inlines each variable at build time only
 * where its full name is written out. They're empty or unset outside an image build.
 */
export const uiBuildInfo: BuildInfo = {
  version: process.env.NEXT_PUBLIC_BUILD_VERSION || 'Local build',
  buildTime: process.env.NEXT_PUBLIC_BUILD_TIME,
  gitCommit: process.env.NEXT_PUBLIC_BUILD_COMMIT,
  gitBranch: process.env.NEXT_PUBLIC_BUILD_BRANCH,
};

export interface BuildRow {
  label: 'Version' | 'Built' | 'Commit' | 'Branch';
  value: string;
  href?: string;
}

const isKnown = (value?: string | null): value is string => !!value && value !== 'unknown';

/** The rows to show for a build: nothing for a missing value, and the branch only when it isn't master. */
export function buildRows({ version, buildTime, gitCommit, gitBranch }: BuildInfo): BuildRow[] {
  const rows: BuildRow[] = [];
  if (version) rows.push({ label: 'Version', value: version });
  if (buildTime) rows.push({ label: 'Built', value: formatDateTime(buildTime) });
  if (isKnown(gitCommit)) {
    rows.push({ label: 'Commit', value: gitCommit.slice(0, 7), href: `${REPO_URL}/commit/${gitCommit}` });
  } else if (gitCommit) {
    rows.push({ label: 'Commit', value: gitCommit });
  }
  if (isKnown(gitBranch) && gitBranch !== 'master') rows.push({ label: 'Branch', value: gitBranch });
  return rows;
}

/** Both builds as plain text for a bug report, with full commit hashes and UTC times. */
export function buildDetailsText(ui: BuildInfo, api?: BuildInfo | null): string {
  return [describe('Comics Hub', ui), api ? describe('API', api) : 'API: unavailable'].join('\n');
}

function describe(name: string, { version, buildTime, gitCommit, gitBranch }: BuildInfo): string {
  const details = [buildTime && `built ${buildTime}`, gitCommit && `commit ${gitCommit}`, gitBranch && `branch ${gitBranch}`];
  return [`${name}: ${version ?? 'unknown version'}`, ...details.filter(Boolean)].join(', ');
}
