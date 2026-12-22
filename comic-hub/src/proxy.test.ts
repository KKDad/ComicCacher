import { NextRequest } from 'next/server';
import { unstable_doesMiddlewareMatch } from 'next/experimental/testing/server';
import { config, proxy } from './proxy';
import { mockJwt } from '@/test/mock-jwt';

const validJwt = mockJwt(600);
const expiredJwt = mockJwt(-60);

function cookieHeader(cookies: Record<string, string>) {
  return Object.entries(cookies).map(([name, value]) => `${name}=${value}`).join('; ');
}

function createRequest(cookies: Record<string, string> = {}, url = 'http://localhost/comics/1/read') {
  const cookie = cookieHeader(cookies);
  return new NextRequest(url, { headers: cookie ? { cookie } : {} });
}

function refreshSucceeds() {
  vi.mocked(global.fetch).mockResolvedValue(
    new Response(JSON.stringify({ data: { refreshToken: { token: 'new-jwt', refreshToken: 'new-refresh' } } })),
  );
}

// A request header proxy forwards to the render
function forwardedHeader(response: Response, name: string) {
  return response.headers.get(`x-middleware-request-${name}`) ?? undefined;
}

describe('proxy', () => {
  beforeEach(() => {
    vi.spyOn(global, 'fetch');
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('passes through without a refresh cookie', async () => {
    const cookies = { 'comic-hub-jwt': expiredJwt };
    const response = await proxy(createRequest(cookies));
    expect(global.fetch).not.toHaveBeenCalled();
    expect(response.cookies.getAll()).toEqual([]);
    expect(forwardedHeader(response, 'cookie')).toBe(cookieHeader(cookies));
  });

  it('forwards the requested path and query to the render', async () => {
    const response = await proxy(createRequest({}, 'http://localhost/comics/1/read?date=2026-09-01'));
    expect(forwardedHeader(response, 'x-pathname')).toBe('/comics/1/read?date=2026-09-01');
  });

  it('gives the render a request id for its API calls', async () => {
    const response = await proxy(createRequest());
    expect(forwardedHeader(response, 'x-request-id')).toMatch(/^[0-9a-f]{8}$/);
  });

  it('sends the page a policy with the nonce it forwards to the render', async () => {
    const response = await proxy(createRequest());

    const nonce = forwardedHeader(response, 'x-nonce');
    const policy = response.headers.get('content-security-policy');
    expect(policy).toContain(`'nonce-${nonce}'`);
    expect(forwardedHeader(response, 'content-security-policy')).toBe(policy);
  });

  it('keeps the policy when it replaces the tokens', async () => {
    refreshSucceeds();
    const response = await proxy(createRequest({ 'comic-hub-jwt': expiredJwt, 'comic-hub-refresh': 'old-refresh' }));

    expect(response.headers.get('content-security-policy')).toContain("script-src 'self' 'nonce-");
  });

  it('leaves the RSC request marker out of the forwarded path', async () => {
    const response = await proxy(createRequest({}, 'http://localhost/comics?q=dog&_rsc=abc123'));
    expect(forwardedHeader(response, 'x-pathname')).toBe('/comics?q=dog');
  });

  it('passes through while the access token is still valid', async () => {
    const response = await proxy(createRequest({ 'comic-hub-jwt': validJwt, 'comic-hub-refresh': 'refresh' }));
    expect(global.fetch).not.toHaveBeenCalled();
    expect(response.cookies.getAll()).toEqual([]);
  });

  it('refreshes an expired access token and forwards the new one to the render', async () => {
    refreshSucceeds();
    const response = await proxy(createRequest({ 'comic-hub-jwt': expiredJwt, 'comic-hub-refresh': 'old-refresh' }));

    const body = JSON.parse(vi.mocked(global.fetch).mock.calls[0][1]!.body as string);
    expect(body.variables).toEqual({ refreshToken: 'old-refresh' });
    expect(response.cookies.get('comic-hub-jwt')?.value).toBe('new-jwt');
    expect(response.cookies.get('comic-hub-refresh')?.value).toBe('new-refresh');
    expect(forwardedHeader(response, 'cookie')).toContain('comic-hub-jwt=new-jwt');
    expect(forwardedHeader(response, 'cookie')).toContain('comic-hub-refresh=new-refresh');
  });

  it('refreshes when the access cookie is missing', async () => {
    refreshSucceeds();
    const response = await proxy(createRequest({ 'comic-hub-refresh': 'old-refresh' }));
    expect(response.cookies.get('comic-hub-jwt')?.value).toBe('new-jwt');
  });

  it('keeps remember-me sessions persistent', async () => {
    refreshSucceeds();
    const response = await proxy(createRequest({
      'comic-hub-jwt': expiredJwt,
      'comic-hub-refresh': 'old-refresh',
      'comic-hub-remember': '1',
    }));
    expect(response.cookies.get('comic-hub-jwt')?.maxAge).toBe(604800);
    expect(response.cookies.get('comic-hub-refresh')?.maxAge).toBe(604800);
  });

  it('sets session cookies without remember-me', async () => {
    refreshSucceeds();
    const response = await proxy(createRequest({ 'comic-hub-jwt': expiredJwt, 'comic-hub-refresh': 'old-refresh' }));
    expect(response.cookies.get('comic-hub-jwt')?.maxAge).toBeUndefined();
    expect(response.cookies.get('comic-hub-refresh')?.maxAge).toBeUndefined();
  });

  it('clears the auth cookies when the refresh is rejected', async () => {
    vi.mocked(global.fetch).mockResolvedValue(new Response(JSON.stringify({ data: { refreshToken: null } })));
    const cookies = {
      'comic-hub-jwt': expiredJwt,
      'comic-hub-refresh': 'revoked',
      'comic-hub-remember': '1',
    };
    const response = await proxy(createRequest(cookies));
    for (const name of ['comic-hub-jwt', 'comic-hub-refresh', 'comic-hub-remember']) {
      expect(response.cookies.get(name)?.value).toBe('');
    }
    // The render sees the request's own cookies, so getCurrentUser() rejects them and the layout redirects
    expect(forwardedHeader(response, 'cookie')).toBe(cookieHeader(cookies));
  });

  it.each([
    ['is unreachable', () => Promise.reject(new TypeError('fetch failed'))],
    ['answers with an error page', async () => new Response('<html>Bad Gateway</html>', { status: 502 })],
  ])('keeps the auth cookies when the backend %s', async (_, answer) => {
    vi.mocked(global.fetch).mockImplementation(answer);
    const response = await proxy(createRequest({ 'comic-hub-jwt': expiredJwt, 'comic-hub-refresh': 'old-refresh' }));
    expect(response.cookies.getAll()).toEqual([]);
  });
});

describe('proxy matcher', () => {
  it.each(['/', '/comics/1/read', '/login', '/admin/users'])('runs on %s', (url) => {
    expect(unstable_doesMiddlewareMatch({ config, url })).toBe(true);
  });

  it.each([
    '/api/graphql',
    '/api/v1/comics/1/avatar',
    '/_next/static/chunks/app.js',
    '/_next/image?url=x',
    '/favicon.ico',
    '/icon.svg',
    '/icon-192.png',
    '/apple-icon.png',
    '/manifest.webmanifest',
  ])('skips %s', (url) => {
    expect(unstable_doesMiddlewareMatch({ config, url })).toBe(false);
  });
});
