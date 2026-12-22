import { cookies } from 'next/headers';
import { NextResponse, type NextRequest } from 'next/server';
import { JWT_COOKIE, REFRESH_COOKIE, REMEMBER_COOKIE } from '@/lib/auth/constants';
import { callApi, type ApiAnswer } from '@/lib/auth/api-call';
import { API_UNAVAILABLE, errorResponse } from '@/lib/auth/auth-route';
import { clearAuthCookies, isAccessTokenUsable, refreshTokens, setAuthCookies } from '@/lib/auth/tokens';
import { REQUEST_ID_HEADER, resolveRequestId } from '@/lib/server-log';

// Echoes the request id so the browser's devtools show the id to look for in the logs
export async function POST(request: NextRequest) {
  const requestId = resolveRequestId(request.headers.get(REQUEST_ID_HEADER));
  const response = await handle(request, requestId);
  response.headers.set(REQUEST_ID_HEADER, requestId);
  return response;
}

async function handle(request: NextRequest, requestId: string): Promise<NextResponse> {
  const cookieStore = await cookies();
  const jwt = cookieStore.get(JWT_COOKIE)?.value;
  const refresh = cookieStore.get(REFRESH_COOKIE)?.value;
  const body = await request.text();

  // An expired token isn't worth sending: the API would treat the request as anonymous, and answer FORBIDDEN or
  // leave out the user's own data instead of asking for a refresh
  if (jwt && isAccessTokenUsable(jwt)) {
    const answer = await callApi(body, requestId, jwt);
    if (!isAuthError(answer)) return toResponse(answer);
  }

  if (!refresh) return signedOutResponse();
  const result = await refreshTokens(refresh, requestId);
  if (result === 'rejected') return signedOutResponse();
  if (result === 'unavailable') return errorResponse(API_UNAVAILABLE, 502);

  const response = toResponse(await callApi(body, requestId, result.token));
  const rememberMe = cookieStore.get(REMEMBER_COOKIE)?.value === '1';
  setAuthCookies(response.cookies, result.token, result.refreshToken, rememberMe);
  return response;
}

function toResponse({ status, json }: ApiAnswer<unknown>): NextResponse {
  return json ? NextResponse.json(json, { status }) : errorResponse(API_UNAVAILABLE, 502);
}

function signedOutResponse(): NextResponse {
  const response = errorResponse('Unauthorized', 401);
  clearAuthCookies(response.cookies);
  return response;
}

// The API can reject a token with a 401, or with a 200 that carries a GraphQL error
function isAuthError({ status, json }: ApiAnswer<unknown>): boolean {
  return status === 401 || (json?.errors ?? []).some(
    ({ extensions }) => extensions?.classification === 'UNAUTHORIZED' || extensions?.errorCode === 'UNAUTHENTICATED',
  );
}
