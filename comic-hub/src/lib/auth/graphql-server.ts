import 'server-only';
import { cookies } from 'next/headers';
import { callApi } from './api-call';
import { JWT_COOKIE } from './constants';
import { getRequestId } from '@/lib/request-id';
import { documentOperationName } from '@/lib/graphql-operation';

/**
 * Runs a GraphQL operation against the API as the signed-in user (the JWT cookie, when there is one).
 * Throws on a non-2xx status or any GraphQL error, so callers treat a partial result as a failure.
 */
export async function serverGraphql<TData>(query: string, variables?: Record<string, unknown>): Promise<TData> {
  const cookieStore = await cookies();
  const jwt = cookieStore.get(JWT_COOKIE)?.value;
  const requestId = await getRequestId();
  const operationName = documentOperationName(query);

  const { status, json } = await callApi<TData>(
    JSON.stringify({ query, variables, ...(operationName && { operationName }) }),
    requestId,
    jwt,
  );
  if (!json || status >= 400) {
    throw new Error(`GraphQL request failed: ${status}`);
  }
  if (json.errors?.length) {
    throw new Error(json.errors[0].message);
  }
  return json.data as TData;
}
