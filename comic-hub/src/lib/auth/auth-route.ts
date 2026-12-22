import { NextResponse, type NextRequest } from 'next/server';
import type { ZodType } from 'zod';
import { callApi, isApiFailure, type GraphqlBody } from './api-call';
import { setAuthCookies } from './tokens';
import { REQUEST_ID_HEADER, resolveRequestId } from '@/lib/server-log';

/** Shown by the forms and returned by `/api/graphql` when the API is down or broken. */
export const API_UNAVAILABLE = 'Comics Hub is having trouble reaching its server. Please try again in a few minutes.';

interface AuthRoute<TInput, TData, TVariables> {
  schema: ZodType<TInput>;
  document: { toString(): string };
  variables: (input: TInput) => TVariables;
  respond: (answer: GraphqlBody<TData>, input: TInput) => NextResponse;
}

interface SignedInUser {
  token: string;
  refreshToken: string;
  username: string;
  displayName: string | null;
}

/** An error the auth forms show as is. */
export function errorResponse(error: string, status: number): NextResponse {
  return NextResponse.json({ error }, { status });
}

/** Signs the user in: sets the auth cookies and returns who they are, without the tokens. */
export function signedInResponse(user: SignedInUser, rememberMe: boolean): NextResponse {
  const response = NextResponse.json({ user: { username: user.username, displayName: user.displayName } });
  setAuthCookies(response.cookies, user.token, user.refreshToken, rememberMe);
  return response;
}

/**
 * The POST handler of a form that works without a session: checks the form's input, sends one GraphQL operation and lets
 * `respond` turn the answer into a response. Bad input gets a 400 and an API that is down or broken a 502.
 */
export function authRoute<TInput, TData, TVariables>(route: AuthRoute<TInput, TData, TVariables>) {
  return async (request: NextRequest): Promise<NextResponse> => {
    const requestId = resolveRequestId(request.headers.get(REQUEST_ID_HEADER));
    const response = await handle(route, request, requestId);
    response.headers.set(REQUEST_ID_HEADER, requestId);
    return response;
  };
}

async function handle<TInput, TData, TVariables>(
  { schema, document, variables, respond }: AuthRoute<TInput, TData, TVariables>,
  request: NextRequest,
  requestId: string,
): Promise<NextResponse> {
  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return errorResponse('Invalid request', 400);
  }

  const parsed = schema.safeParse(body);
  if (!parsed.success) return errorResponse(parsed.error.issues[0].message, 400);

  const answer = await callApi<TData>(
    JSON.stringify({ query: document.toString(), variables: variables(parsed.data) }),
    requestId,
  );
  if (!answer.json || isApiFailure(answer)) return errorResponse(API_UNAVAILABLE, 502);
  return respond(answer.json, parsed.data);
}
