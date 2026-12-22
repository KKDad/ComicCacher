import { GRAPHQL_ENDPOINT } from './constants';
import { logSafely, operationName, timedGraphqlFetch } from '@/lib/server-log';

// Shared by the /api route handlers, server components and proxy.ts, so not 'server-only'

export interface GraphqlError {
  message: string;
  extensions?: { classification?: string; errorCode?: string };
}

export interface GraphqlBody<TData> {
  data?: TData | null;
  errors?: GraphqlError[];
}

/** The API's HTTP status and JSON body. `json` is undefined when the answer isn't JSON or the API can't be reached (status 502). */
export interface ApiAnswer<TData> {
  status: number;
  json?: GraphqlBody<TData>;
}

/** Sends a GraphQL request body to the API, as the user when there is a `jwt`. Never throws: check the answer with `isApiFailure`. */
export async function callApi<TData>(body: string, requestId: string, jwt?: string): Promise<ApiAnswer<TData>> {
  let res: Response;
  try {
    res = await timedGraphqlFetch(GRAPHQL_ENDPOINT, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', ...(jwt && { Authorization: `Bearer ${jwt}` }) },
      body,
      cache: 'no-store',
    }, requestId);
  } catch (error) {
    // fetch() only says "fetch failed"; its cause names the network error
    const reason = error instanceof Error && error.cause ? error.cause : error;
    logSafely('warn', `graphql ${operationName(body)} got no answer: ${String(reason)} req=${requestId}`);
    return { status: 502 };
  }

  try {
    return { status: res.status, json: await res.json() };
  } catch {
    // The parse error quotes the body, which can hold tokens, so it isn't logged
    logSafely('warn', `graphql ${operationName(body)} got a ${res.status} answer that isn't JSON req=${requestId}`);
    return { status: res.status };
  }
}

/** True when the API couldn't handle the request, which says nothing about the user's input or tokens. */
export function isApiFailure({ status, json }: ApiAnswer<unknown>): boolean {
  return !json || status >= 500 || (json.errors ?? []).some((e) => e.extensions?.errorCode === 'INTERNAL_ERROR');
}
