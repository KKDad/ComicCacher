import { cookies } from 'next/headers';
import { NextResponse } from 'next/server';
import { callApi, isApiFailure } from '@/lib/auth/api-call';
import { JWT_COOKIE, REFRESH_COOKIE } from '@/lib/auth/constants';
import { clearAuthCookies, isAccessTokenUsable, refreshTokens } from '@/lib/auth/tokens';
import { getRequestId } from '@/lib/request-id';
import { LogoutDocument, type LogoutMutation } from '@/generated/graphql';

/** Revokes the user's tokens in the API and clears the cookies. The cookies are cleared even when the API can't be reached. */
export async function POST() {
  await revokeTokens();
  const response = NextResponse.json({ success: true });
  clearAuthCookies(response.cookies);
  return response;
}

async function revokeTokens(): Promise<void> {
  const requestId = await getRequestId();
  const token = await usableAccessToken(requestId);
  if (!token) return;

  const answer = await callApi<LogoutMutation>(JSON.stringify({ query: LogoutDocument.toString() }), requestId, token);
  if (isApiFailure(answer) || !answer.json?.data?.logout) {
    console.warn(`Logout did not revoke the user's tokens req=${requestId}`);
  }
}

// The API only knows whose tokens to revoke from a valid access token, so an expired one is refreshed first
async function usableAccessToken(requestId: string): Promise<string | undefined> {
  const cookieStore = await cookies();
  const jwt = cookieStore.get(JWT_COOKIE)?.value;
  if (jwt && isAccessTokenUsable(jwt)) return jwt;

  const refresh = cookieStore.get(REFRESH_COOKIE)?.value;
  if (!refresh) return undefined;
  const tokens = await refreshTokens(refresh, requestId);
  return typeof tokens === 'string' ? undefined : tokens.token;
}
