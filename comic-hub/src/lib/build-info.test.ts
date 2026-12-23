import { REPO_URL, buildDetailsText, buildRows, type BuildInfo } from './build-info';

const SHA = '1e18afe2aaaabbbbccccddddeeeeffff00001111';
const FULL: BuildInfo = { version: '2.8.0', buildTime: '2026-12-23T15:14:00Z', gitCommit: SHA, gitBranch: 'master' };

describe('buildRows', () => {
  it('shows the version, local build time and a linked short commit', () => {
    const [version, built, commit, ...rest] = buildRows(FULL);
    expect(version).toEqual({ label: 'Version', value: '2.8.0' });
    expect(built.value).toMatch(/Dec 23, 2026.*10:14/);
    expect(commit).toEqual({ label: 'Commit', value: '1e18afe', href: `${REPO_URL}/commit/${SHA}` });
    expect(rest).toEqual([]);
  });

  it.each<[string, BuildInfo, string[]]>([
    ['a feature branch', { ...FULL, gitBranch: 'feature/x' }, ['Version', 'Built', 'Commit', 'Branch']],
    ['an unknown branch', { ...FULL, gitBranch: 'unknown' }, ['Version', 'Built', 'Commit']],
    ['only a version', { version: 'Local build' }, ['Version']],
    ['empty and null values', { version: null, buildTime: '', gitCommit: null, gitBranch: '' }, []],
  ])('picks the rows for %s', (_, info, labels) => {
    expect(buildRows(info).map((row) => row.label)).toEqual(labels);
  });

  it('does not link an unknown commit', () => {
    expect(buildRows({ gitCommit: 'unknown' })).toEqual([{ label: 'Commit', value: 'unknown' }]);
  });
});

describe('buildDetailsText', () => {
  it.each<[string, BuildInfo, BuildInfo | null | undefined, string]>([
    [
      'both builds',
      FULL,
      { version: '2.7.4', gitCommit: 'unknown' },
      `Comics Hub: 2.8.0, built 2026-12-23T15:14:00Z, commit ${SHA}, branch master\nAPI: 2.7.4, commit unknown`,
    ],
    ['an unreachable API', { version: 'Local build' }, undefined, 'Comics Hub: Local build\nAPI: unavailable'],
    ['an API without a version', { version: 'Local build' }, {}, 'Comics Hub: Local build\nAPI: unknown version'],
  ])('describes %s', (_, ui, api, text) => {
    expect(buildDetailsText(ui, api)).toBe(text);
  });
});

describe('uiBuildInfo', () => {
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.resetModules();
  });

  it.each([
    ['2.8.0', '2.8.0'],
    ['', 'Local build'],
  ])('reads version "%s" as "%s"', async (env, expected) => {
    vi.stubEnv('NEXT_PUBLIC_BUILD_VERSION', env);
    vi.resetModules();
    const { uiBuildInfo } = await import('./build-info');
    expect(uiBuildInfo.version).toBe(expected);
  });
});
