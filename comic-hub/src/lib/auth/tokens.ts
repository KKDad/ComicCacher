import type { NextResponse } from 'next/server';
import { callApi, isApiFailure } from './api-call';
import { JWT_COOKIE, REFRESH_COOKIE, REMEMBER_COOKIE, COOKIE_MAX_AGE } from './constants';
import { RefreshTokenDocument, type RefreshTokenMutation } from '@/generated/graphql';

// Shared by the /api route handlers and proxy.ts, so not 'server-only'

export interface TokenPair {
  token: string;
  refreshToken: string;
}

/**
 * New tokens for a refresh token. `rejected` means the API turned the token down, so the session is over; `unavailable` means
 * it couldn't say. Only `rejected` may clear the cookies: requests that arrive together with the same expired token each
 * refresh it (the API doesn't revoke the old one), and one that hits a network error must not sign the user out.
 */
export async function refreshTokens(refreshToken: string, requestId: string): Promise<TokenPair | 'rejected' | 'unavailable'> {
  const answer = await callApi<RefreshTokenMutation>(
    JSON.stringify({ query: RefreshTokenDocument.toString(), variables: { refreshToken } }),
    requestId,
  );
  if (isApiFailure(answer)) return 'unavailable';

  const tokens = answer.json?.data?.refreshToken;
  return tokens ? { token: tokens.token, refreshToken: tokens.refreshToken } : 'rejected';
}

function authCookieOptions(rememberMe: boolean) {
  return {
    httpOnly: true,
    secure: process.env.NODE_ENV === 'production',
    sameSite: 'lax' as const,
    path: '/',
    ...(rememberMe ? { maxAge: COOKIE_MAX_AGE } : {}),
  };
}

/**
 * Sets the auth cookies: for a week with `rememberMe`, otherwise until the browser closes. The remember cookie, which tells
 * the next refresh which of the two to keep, is written along with them so that all three expire together.
 */
export function setAuthCookies(cookies: NextResponse['cookies'], token: string, refresh: string, rememberMe: boolean) {
  const options = authCookieOptions(rememberMe);
  cookies.set(JWT_COOKIE, token, options);
  cookies.set(REFRESH_COOKIE, refresh, options);
  if (rememberMe) {
    cookies.set(REMEMBER_COOKIE, '1', options);
  } else {
    // Drop one left from an earlier "remember me" login
    cookies.delete(REMEMBER_COOKIE);
  }
}

/** Signs the browser out. */
export function clearAuthCookies(cookies: NextResponse['cookies']) {
  cookies.delete(JWT_COOKIE);
  cookies.delete(REFRESH_COOKIE);
  cookies.delete(REMEMBER_COOKIE);
}

/**
 * True when the JWT's `exp` is more than `skewSeconds` away. Reads the payload only; the backend verifies the
 * signature on every call, so this just decides whether a refresh is worth trying.
 */
export function isAccessTokenUsable(jwt: string, skewSeconds = 30): boolean {
  try {
    const payload = jwt.split('.')[1];
    if (!payload) return false;
    const { exp } = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
    if (typeof exp !== 'number') return false;
    return exp - skewSeconds > Date.now() / 1000;
  } catch {
    return false;
  }
}
