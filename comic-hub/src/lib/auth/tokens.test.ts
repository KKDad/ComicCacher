import { NextResponse } from 'next/server';
import { clearAuthCookies, isAccessTokenUsable, refreshTokens, setAuthCookies } from './tokens';
import { encodeJwt, mockJwt } from '@/test/mock-jwt';

describe('isAccessTokenUsable', () => {
  it('accepts a token that expires later', () => {
    expect(isAccessTokenUsable(mockJwt(600))).toBe(true);
  });

  it('rejects an expired token', () => {
    expect(isAccessTokenUsable(mockJwt(-1))).toBe(false);
  });

  it('rejects a token expiring inside the skew window', () => {
    expect(isAccessTokenUsable(mockJwt(10))).toBe(false);
    expect(isAccessTokenUsable(mockJwt(10), 5)).toBe(true);
  });

  it('rejects a token without exp', () => {
    expect(isAccessTokenUsable(encodeJwt({ sub: 'user' }))).toBe(false);
  });

  it('rejects malformed tokens', () => {
    expect(isAccessTokenUsable('not-a-jwt')).toBe(false);
    expect(isAccessTokenUsable('a.!!!.c')).toBe(false);
  });
});

describe('refreshTokens', () => {
  beforeEach(() => {
    vi.spyOn(console, 'log').mockImplementation(() => {});
    vi.spyOn(console, 'warn').mockImplementation(() => {});
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('returns the new tokens', async () => {
    vi.spyOn(global, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ data: { refreshToken: { token: 'new-jwt', refreshToken: 'new-refresh' } } })),
    );
    await expect(refreshTokens('old-refresh', 'req-1')).resolves.toEqual({ token: 'new-jwt', refreshToken: 'new-refresh' });
    const body = JSON.parse(vi.mocked(global.fetch).mock.calls[0][1]!.body as string);
    expect(body.variables).toEqual({ refreshToken: 'old-refresh' });
  });

  const error = (errorCode: string) => async () => new Response(JSON.stringify({ errors: [{ message: 'm', extensions: { errorCode } }] }));

  it.each([
    ['rejected', 'turns the token down', error('UNAUTHENTICATED')],
    ['rejected', 'returns no tokens', async () => new Response('{"data":{"refreshToken":null}}')],
    ['unavailable', 'has an internal error', error('INTERNAL_ERROR')],
    ['unavailable', 'answers 500', async () => new Response('Server Error', { status: 500 })],
    ['unavailable', 'is unreachable', () => Promise.reject(new TypeError('fetch failed'))],
  ])('is %s when the API %s', async (expected, _, answer) => {
    vi.spyOn(global, 'fetch').mockImplementation(answer);
    await expect(refreshTokens('old-refresh', 'req-1')).resolves.toBe(expected);
  });
});

describe('setAuthCookies', () => {
  it('keeps all three cookies for a week with remember-me', () => {
    const { cookies } = NextResponse.json({});
    setAuthCookies(cookies, 'jwt', 'refresh', true);
    const options = { httpOnly: true, sameSite: 'lax', path: '/', maxAge: 604800 };
    expect(cookies.get('comic-hub-jwt')).toMatchObject({ value: 'jwt', ...options });
    expect(cookies.get('comic-hub-refresh')).toMatchObject({ value: 'refresh', ...options });
    expect(cookies.get('comic-hub-remember')).toMatchObject({ value: '1', ...options });
  });

  it('sets session cookies otherwise, and drops a leftover remember cookie', () => {
    const { cookies } = NextResponse.json({});
    setAuthCookies(cookies, 'jwt', 'refresh', false);
    for (const [name, value] of [['comic-hub-jwt', 'jwt'], ['comic-hub-refresh', 'refresh']]) {
      expect(cookies.get(name)).toMatchObject({ value, httpOnly: true });
      expect(cookies.get(name)).not.toHaveProperty('maxAge');
    }
    expect(cookies.get('comic-hub-remember')).toMatchObject({ value: '', expires: new Date(0) });
  });
});

describe('clearAuthCookies', () => {
  it('expires all three cookies', () => {
    const { cookies } = NextResponse.json({});
    clearAuthCookies(cookies);
    expect(cookies.getAll().map(({ name, value, expires }) => [name, value, expires])).toEqual(
      ['comic-hub-jwt', 'comic-hub-refresh', 'comic-hub-remember'].map((name) => [name, '', new Date(0)]),
    );
  });
});
